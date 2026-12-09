/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2020  huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.tungsten.fclcore.mod.curse;

import com.google.gson.JsonParseException;
import com.tungsten.fclcore.download.DefaultDependencyManager;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.mod.ModManager;
import com.tungsten.fclcore.mod.ModpackCompletionException;
import com.tungsten.fclcore.mod.RemoteMod;
import com.tungsten.fclcore.task.FileDownloadTask;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.StringUtils;
import com.tungsten.fclcore.util.function.ExceptionalBiFunction;
import com.tungsten.fclcore.util.function.ExceptionalFunction;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fclcore.util.io.FileUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Complete the CurseForge version.
 */
public final class CurseCompletionTask extends Task<Void> {

    private final DefaultDependencyManager dependency;
    private final DefaultGameRepository repository;
    private final ModManager modManager;
    private final String version;
    private CurseManifest manifest;
    private List<Task<?>> dependencies;
    private final ExceptionalBiFunction<String, String, RemoteMod.File, IOException> fileLookup;
    private final ExceptionalFunction<String, RemoteMod, IOException> modLookup;
    private final List<Exception> metadataFailures = Collections.synchronizedList(new ArrayList<>());

    private final AtomicBoolean allNameKnown = new AtomicBoolean(true);
    private final AtomicInteger finished = new AtomicInteger(0);
    private final AtomicBoolean notFound = new AtomicBoolean(false);

    /**
     * Constructor.
     *
     * @param dependencyManager the dependency manager.
     * @param version           the existent and physical version.
     */
    public CurseCompletionTask(DefaultDependencyManager dependencyManager, String version) {
        this(dependencyManager, version, null);
    }

    /**
     * Constructor.
     *
     * @param dependencyManager the dependency manager.
     * @param version           the existent and physical version.
     * @param manifest          the CurseForgeModpack manifest.
     */
    public CurseCompletionTask(DefaultDependencyManager dependencyManager, String version, CurseManifest manifest) {
        this(dependencyManager, version, manifest,
                (projectId, fileId) -> CurseForgeRemoteModRepository.MODS.getModFile(dependencyManager.getDownloadProvider(), projectId, fileId),
                projectId -> CurseForgeRemoteModRepository.MODS.getModById(dependencyManager.getDownloadProvider(), projectId));
    }

    CurseCompletionTask(DefaultDependencyManager dependencyManager, String version, CurseManifest manifest,
                        ExceptionalBiFunction<String, String, RemoteMod.File, IOException> fileLookup,
                        ExceptionalFunction<String, RemoteMod, IOException> modLookup) {
        this.dependency = dependencyManager;
        this.repository = dependencyManager.getGameRepository();
        this.modManager = repository.getModManager(version);
        this.version = version;
        this.manifest = manifest;
        this.fileLookup = fileLookup;
        this.modLookup = modLookup;

        if (manifest == null)
            try {
                File manifestFile = new File(repository.getVersionRoot(version), "manifest.json");
                if (manifestFile.exists())
                    this.manifest = JsonUtils.GSON.fromJson(FileUtils.readText(manifestFile), CurseManifest.class);
            } catch (Exception e) {
                Logging.LOG.log(Level.WARNING, "Unable to read CurseForge modpack manifest.json", e);
            }

        setStage("fcl.modpack.download");
    }

    @Override
    public Collection<Task<?>> getDependencies() {
        return dependencies;
    }

    @Override
    public boolean isRelyingOnDependencies() {
        return false;
    }

    @Override
    public void execute() throws Exception {
        if (manifest == null)
            return;

        File root = repository.getVersionRoot(version);

        // Because in China, Curse is too difficult to visit,
        // if failed, ignore it and retry next time.
        CurseManifest newManifest = manifest.setFiles(
                manifest.getFiles().parallelStream()
                        .map(file -> {
                            updateProgress(finished.incrementAndGet(), manifest.getFiles().size());
                            if (StringUtils.isBlank(file.getFileName()) || file.getUrl() == null) {
                                try {
                                    RemoteMod.File remoteFile = fileLookup.apply(Integer.toString(file.getProjectID()), Integer.toString(file.getFileID()));
                                    if (remoteFile == null || StringUtils.isBlank(remoteFile.filename()) || StringUtils.isBlank(remoteFile.url()))
                                        throw new IOException("Incomplete CurseForge file metadata: " + file.getProjectID() + "/" + file.getFileID());
                                    validateFileName(remoteFile.filename());
                                    return file.withFileName(remoteFile.filename()).withURL(remoteFile.url()).withHashes(remoteFile.hashes());
                                } catch (FileNotFoundException fof) {
                                    Logging.LOG.log(Level.WARNING, "Could not query api.curseforge.com for deleted mods: " + file.getProjectID() + ", " + file.getFileID(), fof);
                                    notFound.set(true);
                                    metadataFailures.add(fof);
                                    return file;
                                } catch (IOException | JsonParseException e) {
                                    Logging.LOG.log(Level.WARNING, "Unable to fetch the file name projectID=" + file.getProjectID() + ", fileID=" + file.getFileID(), e);
                                    allNameKnown.set(false);
                                    metadataFailures.add(e);
                                    return file;
                                }
                            } else {
                                return file;
                            }
                        })
                        .collect(Collectors.toList()));
        FileUtils.writeText(new File(root, "manifest.json"), JsonUtils.GSON.toJson(newManifest));

        File runDirectory = repository.getRunDirectory(modManager.getInstanceId());
        File resourcePacksRoot = new File(runDirectory, "resourcepacks"), shaderPacksRoot = new File(runDirectory, "shaderpacks");
        finished.set(0);
        dependencies = newManifest.getFiles()
                .stream().parallel()
                .filter(f -> !StringUtils.isBlank(f.getFileName()) && f.getUrl() != null)
                .flatMap(f -> {
                    try {
                        File path = guessFilePath(f, resourcePacksRoot, shaderPacksRoot);
                        if (path == null) {
                            return Stream.empty();
                        }

                        FileDownloadTask task = new FileDownloadTask(
                                dependency.getDownloadProvider().injectURLWithCandidates(f.getUrl().toString()), path,
                                integrityCheck(f.getHashes()));
                        task.setCacheRepository(dependency.getCacheRepository());
                        task.setCaching(true);
                        return Stream.of(task.withCounter("fcl.modpack.download"));
                    } catch (IOException | JsonParseException e) {
                        Logging.LOG.log(Level.WARNING, "Could not query api.curseforge.com for mod: " + f.getProjectID() + ", " + f.getFileID(), e);
                        allNameKnown.set(false);
                        metadataFailures.add(e);
                        if (e instanceof FileNotFoundException) notFound.set(true);
                        return Stream.empty(); // Ignore this file.
                    } finally {
                        updateProgress(finished.incrementAndGet(), newManifest.getFiles().size());
                    }
                })
                .collect(Collectors.toList());

        if (!dependencies.isEmpty()) {
            getProperties().put("total", dependencies.size());
            notifyPropertiesChanged();
        }
    }

    /**
     * Guess where to store the file.
     * @param file The file.
     * @param resourcePacksRoot ./resourcepacks.
     * @param shaderPacksRoot ./shaderpacks.
     * @return ./resourcepacks/$filename or ./shaderpacks/$filename or ./mods/$filename if the file doesn't exist. null if the file existed.
     * @throws IOException If IOException was encountered during getting data from CurseForge.
     */
    private File guessFilePath(CurseManifestFile file, File resourcePacksRoot, File shaderPacksRoot) throws IOException {
        validateFileName(file.getFileName());
        RemoteMod mod = modLookup.apply(Integer.toString(file.getProjectID()));
        int classID = ((CurseAddon) mod.getData()).classId();
        String fileName = file.getFileName();
        switch (classID) {
            case 12: // Resource pack
            case 6552: { // Shader pack
                File res = new File(classID == 12 ? resourcePacksRoot : shaderPacksRoot, fileName);
                return res.exists() ? null : res;
            }
            default: {
                if (modManager.hasSimpleMod(fileName)) {
                    return null;
                }
                return modManager.getSimpleModPath(fileName).toFile();
            }
        }
    }

    @Override
    public boolean doPostExecute() {
        return true;
    }

    @Override
    public void postExecute() throws Exception {
        // Let this task fail if the curse manifest has not been completed.
        // But continue other downloads.
        if (notFound.get() || !allNameKnown.get() || !isDependenciesSucceeded()) {
            ModpackCompletionException failure = notFound.get()
                    ? new ModpackCompletionException(new FileNotFoundException()) : new ModpackCompletionException();
            metadataFailures.forEach(failure::addSuppressed);
            throw failure;
        }
    }

    private static FileDownloadTask.IntegrityCheck integrityCheck(Map<String, String> hashes) {
        if (hashes.containsKey("sha1")) return new FileDownloadTask.IntegrityCheck("SHA-1", hashes.get("sha1"));
        if (hashes.containsKey("md5")) return new FileDownloadTask.IntegrityCheck("MD5", hashes.get("md5"));
        return null;
    }

    // API/manifest names identify one downloaded file, unlike ZIP entries which can be relative paths.
    static void validateFileName(String name) throws IOException {
        if (StringUtils.isBlank(name) || ".".equals(name) || "..".equals(name)
                || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0
                || name.chars().anyMatch(Character::isISOControl)) {
            throw new IOException("Invalid CurseForge file name: " + name);
        }
    }
}
