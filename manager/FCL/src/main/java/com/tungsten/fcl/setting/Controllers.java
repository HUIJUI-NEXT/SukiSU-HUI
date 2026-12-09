package com.tungsten.fcl.setting;

import static com.tungsten.fcl.util.FXUtils.onInvalidating;
import static com.tungsten.fclcore.fakefx.collections.FXCollections.observableArrayList;

import com.google.gson.JsonParseException;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonReader;
import com.huijui.hcl.core.storage.MissingFileImporter;
import com.huijui.hcl.core.storage.LauncherStorage;
import com.tungsten.fcl.control.data.ControlViewGroup;
import com.tungsten.fcl.util.Constants;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.fakefx.beans.Observable;
import com.tungsten.fclcore.fakefx.beans.property.ReadOnlyListProperty;
import com.tungsten.fclcore.fakefx.beans.property.ReadOnlyListWrapper;
import com.tungsten.fclcore.fakefx.collections.ObservableList;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fclcore.util.io.IOUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class Controllers {

    private Controllers() {
    }

    private static final ObservableList<Controller> controllers = observableArrayList(controller -> new Observable[]{controller});
    private static final ReadOnlyListWrapper<Controller> controllersWrapper = new ReadOnlyListWrapper<>(controllers);
    public static Controller DEFAULT_CONTROLLER;

    /**
     * 列表结构操作与初始化互斥：init 在后台线程执行（启动预初始化），
     * 主线程读路径与 init 并发时通过该锁串行化，避免双重扫描与列表结构竞争。
     */
    private static final Object LOCK = new Object();

    private static final List<Runnable> CALLBACKS = new CopyOnWriteArrayList<>();

    public static void checkControllers() {
        synchronized (LOCK) {
            if (controllers.contains(null)) {
                controllers.remove(null);
            }
            if (controllers.isEmpty()) {
                // A caller may arrive before init(). Load user data before generating the
                // default, otherwise an edited 00000000.json would be overwritten.
                addControllersFromDisk();
                if (!controllers.isEmpty()) return;
                try {
                    if (DEFAULT_CONTROLLER == null) {
                        String str = IOUtils.readFullyAsString(Controllers.class.getResourceAsStream("/assets/controllers/00000000.json"));
                        // assets 默认控制器保持完整解析（列表为空场景罕见，一次可接受）
                        DEFAULT_CONTROLLER = Controller.GSON.fromJson(str, Controller.class);
                    }
                    // 必须同步写盘：异步保存未落盘前磁盘上没有布局文件，紧随的扫描会拿到空结果，
                    // 后续兜底逻辑会反复触发保存与清理
                    DEFAULT_CONTROLLER.saveToDiskSync();
                } catch (IOException e) {
                    Logging.LOG.log(Level.SEVERE, "Failed to generate default controller!", e.getMessage());
                }
                addControllersFromDisk();
            }
        }
    }

    /**
     * True if {@link #init()} hasn't been called.
     */
    private static boolean initialized = false;

    public static boolean isInitialized() {
        return initialized;
    }

    private static void updateControllerStorages() {
        // don't update the underlying storage before data loading is completed
        // otherwise it might cause data loss
        if (!initialized)
            return;
        // update storage
        File[] files = new File(FCLPath.CONTROLLER_DIR).listFiles();
        if (files != null) {
            List<String> fileNames = controllers.stream().map(Controller::getFileName).collect(Collectors.toList());
            for (File file : files) {
                // 仅对不在内存列表的布局 json 做孤儿清理：列表加载不完整时（初始化竞态/解析失败），
                // 直接删除会永久丢失用户布局，故改名为 .bak 保留数据；
                // 其余文件（.tmp 在途临时文件、styles/input 等目录）一律不动
                if (file.isFile() && file.getName().endsWith(".json") && !fileNames.contains(file.getName())) {
                    file.renameTo(new File(file.getParentFile(), file.getName() + ".bak"));
                }
            }
        }
        for (Controller controller : controllers) {
            controller.saveToDisk();
        }
    }

    static {
        controllers.addListener(onInvalidating(Controllers::updateControllerStorages));
        controllers.addListener(onInvalidating(Controllers::checkControllers));
    }

    public static void init() {
        synchronized (LOCK) {
            if (initialized)
                return;

            importLegacyControllers();
            addControllersFromDisk();
            checkControllers();

            initialized = true;
        }
        CALLBACKS.forEach(callback -> Schedulers.androidUIThread().execute(callback));
        CALLBACKS.clear();
    }

    /**
     * Upgrade compatibility: copy missing layouts and their dependencies from FCL/control.
     * Existing product files and IDs always win; the legacy source is never modified.
     * Imported styles receive per-controller names so loading a legacy layout cannot
     * replace an existing product layout's globally registered styles.
     */
    private static void importLegacyControllers() {
        File legacyGames = new File(FCLPath.LEGACY_COMMON_DIR);
        File legacyRoot = legacyGames.getParentFile();
        if (legacyRoot == null) return;
        File legacy = new File(legacyRoot, "control");
        File product = new File(FCLPath.CONTROLLER_DIR);
        if (!Files.isDirectory(legacy.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        try {
            Set<String> existingIds = new HashSet<>();
            File[] existing = product.listFiles((dir, name) -> name.endsWith(".json"));
            if (existing != null) for (File file : existing) {
                if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) continue;
                try { existingIds.add(readControllerId(file.toPath())); }
                catch (IOException | RuntimeException ignored) { }
            }
            JsonArray buttonStyles = readLegacyStyleList(new File(legacy, "styles/button_styles.json"));
            JsonArray directionStyles = readLegacyStyleList(new File(legacy, "styles/direction_styles.json"));
            Map<Path, String> copiedIds = new HashMap<>();
            MissingFileImporter.Result result = MissingFileImporter.importMissing(legacy, product, relative -> {
                if (relative.getNameCount() == 1) {
                    if (!relative.toString().endsWith(".json")) return null;
                    String id = readControllerId(legacy.toPath().resolve(relative));
                    if (existingIds.contains(id)) return null;
                    Path name = LauncherStorage.instance(product, id + ".json").toPath().getFileName();
                    copiedIds.put(relative, id);
                    return name;
                }
                String name = relative.getFileName().toString();
                return name.endsWith(".tmp") || name.endsWith(".part") ? null : relative;
            }, (source, pending) -> {
                Path relative = legacy.toPath().relativize(source);
                String id = copiedIds.get(relative);
                if (id == null) MissingFileImporter.copyBytes(source, pending);
                else writeImportedController(source, pending, id, buttonStyles, directionStyles);
            });
            if (!result.copied().isEmpty()) Logging.LOG.info("HCL: imported " + result.copied().size() + " missing legacy controller files; original FCL data retained");
            if (!result.errors().isEmpty()) Logging.LOG.warning("HCL: some legacy controller files could not be imported; retry on next start: " + result.errors());
        } catch (IOException | RuntimeException error) {
            Logging.LOG.log(Level.WARNING, "HCL: unable to import legacy controllers; source retained for retry", error);
        }
    }

    private static String readControllerId(Path source) throws IOException {
        try (JsonReader reader = new JsonReader(new InputStreamReader(
                Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS), StandardCharsets.UTF_8))) {
            reader.beginObject();
            while (reader.hasNext()) {
                if ("id".equals(reader.nextName())) {
                    String id = reader.nextString();
                    LauncherStorage.instance(new File(FCLPath.CONTROLLER_DIR), id + ".json");
                    if (id.trim().isEmpty()) throw new IOException("Empty controller id");
                    return id;
                }
                reader.skipValue();
            }
            throw new IOException("Controller id missing");
        }
    }

    private static JsonArray readLegacyStyleList(File source) {
        if (Files.isSymbolicLink(source.toPath().getParent())
                || !Files.isRegularFile(source.toPath(), LinkOption.NOFOLLOW_LINKS)) return new JsonArray();
        try (InputStreamReader reader = new InputStreamReader(
                Files.newInputStream(source.toPath(), LinkOption.NOFOLLOW_LINKS), StandardCharsets.UTF_8)) {
            JsonElement element = JsonParser.parseReader(reader);
            return element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
        } catch (IOException | RuntimeException ignored) {
            return new JsonArray();
        }
    }

    private static void writeImportedController(Path source, Path pending, String id,
                                                JsonArray buttons, JsonArray directions) throws IOException {
        JsonObject json;
        try (InputStreamReader reader = new InputStreamReader(
                Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS), StandardCharsets.UTF_8)) {
            json = JsonParser.parseReader(reader).getAsJsonObject();
        }
        if (!json.has("id") || !json.get("id").isJsonPrimitive()
                || !id.equals(json.get("id").getAsString())) {
            throw new IOException("Controller id changed while importing");
        }
        // Materialize legacy global styles into this copy before namespacing references.
        mergeLegacyStyles(json, "buttonStyles", buttons);
        mergeLegacyStyles(json, "directionStyles", directions);
        String prefix = "Legacy / " + id + " / ";
        for (String key : new String[]{"buttonStyles", "directionStyles"}) {
            for (JsonElement element : json.getAsJsonArray(key)) {
                if (!element.isJsonObject()) continue;
                JsonObject style = element.getAsJsonObject();
                if (style.has("name") && style.get("name").isJsonPrimitive())
                    style.addProperty("name", prefix + style.get("name").getAsString());
            }
        }
        namespaceStyleReferences(json.get("viewGroups"), prefix);
        try (OutputStreamWriter writer = new OutputStreamWriter(Files.newOutputStream(pending), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json, writer);
        }
    }

    private static void mergeLegacyStyles(JsonObject controller, String key, JsonArray globals) {
        JsonArray merged = controller.has(key) && controller.get(key).isJsonArray()
                ? controller.getAsJsonArray(key) : new JsonArray();
        Set<String> names = new HashSet<>();
        for (JsonElement element : merged) {
            if (element.isJsonObject() && element.getAsJsonObject().has("name"))
                names.add(element.getAsJsonObject().get("name").getAsString());
        }
        for (JsonElement element : globals) {
            if (element.isJsonObject() && element.getAsJsonObject().has("name")
                    && names.add(element.getAsJsonObject().get("name").getAsString())) merged.add(element.deepCopy());
        }
        controller.add(key, merged);
    }

    private static void namespaceStyleReferences(JsonElement element, String prefix) {
        if (element == null || element.isJsonNull()) return;
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) namespaceStyleReferences(child, prefix);
        } else if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            JsonElement style = object.get("style");
            if (style != null && style.isJsonPrimitive()) object.addProperty("style", prefix + style.getAsString());
            else if (style != null && style.isJsonObject() && style.getAsJsonObject().has("name")) {
                JsonObject embedded = style.getAsJsonObject();
                embedded.addProperty("name", prefix + embedded.get("name").getAsString());
            }
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) namespaceStyleReferences(entry.getValue(), prefix);
        }
    }

    /**
     * 扫描磁盘布局加入列表，按 id 去重：init 与 checkControllers 可能先后触发扫描，
     * 重复加入会让同一布局文件出现两个实例并发写盘（内容互相覆盖或 .tmp 竞争失败）。
     */
    private static void addControllersFromDisk() {
        for (Controller controller : getControllersFromDisk()) {
            boolean exist = controllers.stream().anyMatch(it -> it.getId().equals(controller.getId()));
            if (!exist) {
                controllers.add(controller);
            }
        }
    }

    private static ArrayList<Controller> getControllersFromDisk() {
        ArrayList<Controller> list = new ArrayList<>();
        List<File> jsons = FileUtils.listFilesByExtension(new File(FCLPath.CONTROLLER_DIR), "json");
        for (File json : jsons) {
            if (json.isFile()) {
                try {
                    // 轻量解析：只读元数据与布局信息，按键数据在使用时按需加载
                    Controller controller = Controller.parseLightweight(json);
                    if (controller == null) {
                        throw new JsonParseException("Controller is null!");
                    }
                    if (controller.getControllerVersion() < Constants.MIN_CONTROLLER_VERSION || controller.getControllerVersion() > Constants.CONTROLLER_VERSION) {
                        // 版本不兼容：跳过该文件（完整加载路径才弹不兼容提示）
                        Logging.LOG.log(Level.WARNING, "File: " + json.getAbsolutePath() + " is incompatible! (controllerVersion " + controller.getControllerVersion() + ")");
                        continue;
                    }
                    if (!json.getName().equals(controller.getFileName())) {
                        controller.renameFile(json.getName(), controller.getFileName());
                        // 文件被重命名，源文件引用同步更新（否则按需加载会读取已删除的旧文件）
                        controller.setFile(new File(FCLPath.CONTROLLER_DIR, controller.getFileName()));
                    }
                    list.add(controller);
                } catch (IOException e) {
                    Logging.LOG.log(Level.WARNING, "Can't read file: " + json.getAbsolutePath(), e.getMessage());
                } catch (JsonParseException e) {
                    Logging.LOG.log(Level.WARNING, "File: " + json.getAbsolutePath(), e.getMessage() + " is broken!");
                    json.renameTo(new File(FCLPath.CONTROLLER_DIR, json.getName() + ".bak"));
                }
            }
        }
        return list;
    }

    public static ObservableList<Controller> getControllers() {
        synchronized (LOCK) {
            if (controllers.contains(null)) {
                controllers.remove(null);
            }
            if (controllers.isEmpty()) {
                // 初始化未完成时先补扫磁盘（内部含默认控制器同步落盘），
                // 仅当磁盘确实无布局时才回退到 assets 默认控制器，避免 assets 数据
                // 进入列表后覆盖磁盘上用户编辑过的同名布局
                checkControllers();
                if (controllers.isEmpty()) controllers.add(DEFAULT_CONTROLLER);
            }
        }
        return controllers;
    }

    public static ReadOnlyListProperty<Controller> controllersProperty() {
        return controllersWrapper.getReadOnlyProperty();
    }

    public static void addController(Controller controller) {
        if (!initialized) return;
        synchronized (LOCK) {
            controllers.add(controller);
        }
    }

    public static void removeControllers(Controller controller) {
        if (!initialized) return;
        synchronized (LOCK) {
            controllers.remove(controller);
        }
    }

    public static Controller findControllerById(String id) {
        synchronized (LOCK) {
            checkControllers();
            return controllers.stream().filter(it -> it.getId().equals(id)).findFirst().orElseGet(() -> {
                Logging.LOG.log(Level.WARNING, "Controller " + id + " not found, fallback to the first one");
                return controllers.get(0);
            });
        }
    }

    public static void addCallback(Runnable callback) {
        if (initialized) {
            callback.run();
            return;
        }
        CALLBACKS.add(callback);
    }

    /**
     * 布局按键数据加载回调（均在主线程回调）。
     */
    public interface ViewGroupLoadCallback {
        void onLoaded(ControlViewGroup viewGroup);

        void onFailed(Throwable e);
    }

    /**
     * 异步申请加载控制器某个布局的完整按键数据：后台线程只解析不触碰模型，
     * 模型填充（setViewData）与监听触发统一回主线程（fakefx 列表监听非线程安全）。
     * 同布局重复申请幂等（已加载直接回调）。
     */
    public static void loadViewGroup(Controller controller, ControlViewGroup viewGroup, ViewGroupLoadCallback callback) {
        if (viewGroup.isDataLoaded()) {
            Schedulers.androidUIThread().execute(() -> callback.onLoaded(viewGroup));
            return;
        }
        Schedulers.io().execute(() -> {
            try {
                ControlViewGroup.ViewData data = controller.loadViewGroupData(viewGroup);
                if (data == null) {
                    throw new IOException("View group not found: " + viewGroup.getId());
                }
                Schedulers.androidUIThread().execute(() -> {
                    viewGroup.setViewData(data);
                    viewGroup.setDataLoaded(true);
                    callback.onLoaded(viewGroup);
                });
            } catch (Exception e) {
                Schedulers.androidUIThread().execute(() -> callback.onFailed(e));
            }
        });
    }

}
