package com.sukisu.hui.ui.util

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.sukisu.hui.data.repository.ThemeStoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream


object ThemePackageStorage {
    
    const val BASE_VERSION = 2
    const val ADAPTIVE_VERSION = 3
    /** Adds the optional static [ThemePackageData.appearance] overlay. */
    const val APPEARANCE_VERSION = 4
    /** Adds the immersive home layout, pill/status sizing and banner image position. */
    const val HOME_STATUS_VERSION = 5

    /**
     * v5 also carries optional custom bottom bar icons (`bottom_bar_icon_<slot>` entries).
     * The version stays at 5 on purpose: managers that already read v5 ignore the extra
     * entries, older ones reject v5 as usual, and the web validator accepts both.
     */
    const val CURRENT_VERSION = HOME_STATUS_VERSION
    const val MIN_SUPPORTED_VERSION = 1
    const val THEME_MIME_TYPE = "application/x-sukisu-theme"

    
    const val ADAPTIVE_TAG = "adaptive"

    fun isSupportedVersion(version: Int): Boolean =
        version in MIN_SUPPORTED_VERSION..CURRENT_VERSION

    private const val THEME_ENTRY = "theme.json"
    private const val BACKGROUND_ENTRY = "background"
    private const val CARD_BACKGROUND_ENTRY = "card_background"
    private const val CARD_STICKER_ENTRY_PREFIX = "card_sticker_"
    private const val BACKGROUND_LIGHT_ENTRY = "background_light"
    private const val BACKGROUND_DARK_ENTRY = "background_dark"
    private const val CARD_BACKGROUND_LIGHT_ENTRY = "card_background_light"
    private const val CARD_BACKGROUND_DARK_ENTRY = "card_background_dark"
    private const val CARD_STICKER_LIGHT_PREFIX = "card_sticker_light_"
    private const val CARD_STICKER_DARK_PREFIX = "card_sticker_dark_"
    private const val BOTTOM_BAR_ICON_ENTRY_PREFIX = "bottom_bar_icon_"
    private const val MAX_JSON_BYTES = 64L * 1024
    private const val MAX_BACKGROUND_BYTES = 64L * 1024 * 1024
    
    private const val MAX_EXTRACTED_IMAGE_BYTES = 256L * 1024 * 1024
    
    private const val STREAM_BUFFER_SIZE = 256 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        // Keep exported theme.json compact and avoid writing explicit nulls that older/third
        // party validators may not expect. Missing nullable fields decode as null.
        explicitNulls = false
    }

    fun packageFileName(): String {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        return "SukiSU-theme-$stamp.sukisu"
    }

    suspend fun export(
        context: Context,
        uri: Uri,
        data: ThemePackageData,
        backgroundFile: File?,
        cardBackgroundFile: File? = null,
        cardStickerFiles: List<File> = emptyList(),
        adaptive: ThemePackageAdaptiveExport? = null,
        bottomBarIconFiles: Map<String, File> = emptyMap(),
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val output = context.contentResolver.openOutputStream(uri)
                ?: error("Cannot open the destination file")
            BufferedOutputStream(output).use {
                writeEncryptedZip(
                    it,
                    data,
                    backgroundFile,
                    cardBackgroundFile,
                    cardStickerFiles,
                    adaptive,
                    bottomBarIconFiles,
                )
            }
        }
    }

    
    suspend fun exportToFile(
        file: File,
        data: ThemePackageData,
        backgroundFile: File?,
        cardBackgroundFile: File? = null,
        cardStickerFiles: List<File> = emptyList(),
        adaptive: ThemePackageAdaptiveExport? = null,
        bottomBarIconFiles: Map<String, File> = emptyMap(),
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            BufferedOutputStream(file.outputStream()).use {
                writeEncryptedZip(
                    it,
                    data,
                    backgroundFile,
                    cardBackgroundFile,
                    cardStickerFiles,
                    adaptive,
                    bottomBarIconFiles,
                )
            }
        }
    }

    private fun writeEncryptedZip(
        output: OutputStream,
        data: ThemePackageData,
        backgroundFile: File?,
        cardBackgroundFile: File?,
        cardStickerFiles: List<File>,
        adaptive: ThemePackageAdaptiveExport?,
        bottomBarIconFiles: Map<String, File> = emptyMap(),
    ) {
        val usesImmersiveHome = data.homeLayout == HomeLayout.IMMERSIVE.value ||
            adaptive?.light?.data?.homeLayout == HomeLayout.IMMERSIVE.value ||
            adaptive?.dark?.data?.homeLayout == HomeLayout.IMMERSIVE.value
        // Custom bottom bar icons ride on the v5 format: managers that cannot read them reject
        // the package instead of applying everything except the icons.
        val usesBottomBarIcons = bottomBarIconFiles.isNotEmpty()
        val packageData = if (adaptive != null) {
            validateAdaptiveExport(adaptive)
            data.copy(
                version = when {
                    usesImmersiveHome || usesBottomBarIcons -> HOME_STATUS_VERSION
                    data.appearance != null -> APPEARANCE_VERSION
                    else -> ADAPTIVE_VERSION
                },
                adaptive = true,
                light = adaptive.light.data,
                dark = adaptive.dark.data,
                // Image presence lives on the variants; keep the top-level flags out of the way.
                hasBackground = null,
                hasCardBackground = null,
                homeCardStickerTransforms = null,
                homeLayout = null,
                homeStatusAlignment = null,
                homeStatusScale = null,
                homePillScale = null,
                homeStatusWidthFraction = null,
                homeCardImageStyle = null,
                showHomeCardImageWithoutBackground = null,
            )
        } else {
            data.copy(
                version = when {
                    usesImmersiveHome || usesBottomBarIcons -> HOME_STATUS_VERSION
                    data.appearance != null -> APPEARANCE_VERSION
                    data.version >= ADAPTIVE_VERSION -> BASE_VERSION
                    else -> data.version
                },
                adaptive = false,
                light = null,
                dark = null,
            )
        }

        val encrypted = ThemePackageCrypto.encryptingStream(output)
        ZipOutputStream(encrypted).use { zip ->
            // Theme images are already compressed (WebP/PNG/JPEG); deflating them again
            // burns seconds of CPU on large packages for almost no size gain.
            zip.setLevel(Deflater.NO_COMPRESSION)
            zip.putNextEntry(ZipEntry(THEME_ENTRY))
            zip.write(json.encodeToString(ThemePackageData.serializer(), packageData).toByteArray())
            zip.closeEntry()
            if (adaptive != null) {
                writeVariantEntries(zip, adaptive.light, BACKGROUND_LIGHT_ENTRY, CARD_BACKGROUND_LIGHT_ENTRY, CARD_STICKER_LIGHT_PREFIX)
                writeVariantEntries(zip, adaptive.dark, BACKGROUND_DARK_ENTRY, CARD_BACKGROUND_DARK_ENTRY, CARD_STICKER_DARK_PREFIX)
            } else {
                if (data.hasBackground == true && backgroundFile != null && backgroundFile.isFile) {
                    zip.putNextEntry(ZipEntry(BACKGROUND_ENTRY))
                    backgroundFile.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                if (data.hasCardBackground == true && cardBackgroundFile != null && cardBackgroundFile.isFile) {
                    zip.putNextEntry(ZipEntry(CARD_BACKGROUND_ENTRY))
                    cardBackgroundFile.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                cardStickerFiles.filter { it.isFile }.forEachIndexed { index, file ->
                    zip.putNextEntry(ZipEntry(CARD_STICKER_ENTRY_PREFIX + index))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            bottomBarIconFiles.entries
                .filter { (slot, file) -> file.isFile && BottomBarIconSlot.fromKey(slot) != null }
                .forEach { (slot, file) ->
                    zip.putNextEntry(ZipEntry(BOTTOM_BAR_ICON_ENTRY_PREFIX + slot))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
    }

    
    private fun validateAdaptiveExport(adaptive: ThemePackageAdaptiveExport) {
        listOf(adaptive.light, adaptive.dark).forEach { variant ->
            if (variant.data.hasBackground == true && variant.backgroundFile?.isFile != true) {
                error("Adaptive background image is missing")
            }
            if (variant.data.hasCardBackground == true && variant.cardBackgroundFile?.isFile != true) {
                error("Adaptive card background image is missing")
            }
        }
    }

    private fun writeVariantEntries(
        zip: ZipOutputStream,
        variant: ThemePackageVariantExport,
        backgroundEntry: String,
        cardBackgroundEntry: String,
        stickerPrefix: String,
    ) {
        if (variant.data.hasBackground == true &&
            variant.backgroundFile != null &&
            variant.backgroundFile.isFile
        ) {
            zip.putNextEntry(ZipEntry(backgroundEntry))
            variant.backgroundFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        if (variant.data.hasCardBackground == true &&
            variant.cardBackgroundFile != null &&
            variant.cardBackgroundFile.isFile
        ) {
            zip.putNextEntry(ZipEntry(cardBackgroundEntry))
            variant.cardBackgroundFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        variant.cardStickerFiles.filter { it.isFile }.forEachIndexed { index, file ->
            zip.putNextEntry(ZipEntry(stickerPrefix + index))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }

    suspend fun import(context: Context, uri: Uri): Result<ImportedTheme> = withContext(Dispatchers.IO) {
        runCatching {
            withDecryptedZip(context, uri) { zip -> parseThemeZip(context, zip) }
        }
    }

    /**
     * Reads `theme.json` without extracting the images. Used by the store upload form to show
     * whether the selected package is adaptive before the user submits it.
     */
    suspend fun inspect(context: Context, uri: Uri): Result<ThemePackageData> = withContext(Dispatchers.IO) {
        runCatching {
            withDecryptedZip(context, uri) { zip -> readThemeJson(zip) }
        }
    }

    /**
     * Decrypts and reads the ZIP in one streaming pass. The previous implementation wrote a
     * full decrypted copy and then read it again, doubling the I/O for large packages.
     * Closing the ZIP closes the cipher stream, which drains the remainder so the GCM tag
     * is still verified.
     */
    private fun <T> withDecryptedZip(
        context: Context,
        uri: Uri,
        block: (ZipInputStream) -> T,
    ): T {
        val raw = context.contentResolver.openInputStream(uri)
            ?: error("Cannot open the theme package")
        raw.use { input ->
            val limited = LimitedInputStream(input, ThemeStoreRepository.MAX_PACKAGE_BYTES)
            ThemePackageCrypto.decryptingStream(limited).use { decrypted ->
                BufferedInputStream(decrypted, STREAM_BUFFER_SIZE).use { buffered ->
                    ZipInputStream(buffered).use { zip ->
                        return block(zip)
                    }
                }
            }
        }
    }

    private fun readThemeJson(zip: ZipInputStream): ThemePackageData {
        var themeText: String? = null
        var entry: ZipEntry? = zip.nextEntry
        while (entry != null) {
            if (entry.name == THEME_ENTRY) {
                themeText = readLimited(zip).toString(Charsets.UTF_8)
                break
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }
        val text = themeText ?: error("theme.json is missing")
        val data = json.decodeFromString(ThemePackageData.serializer(), text)
        validateVersionedData(data)
        return data
    }

    /**
     * Older managers reject newer packages instead of applying only part of the theme. Keep that
     * rule for the overlay: a manager that cannot read it must not silently render default
     * colors over the author's background.
     */
    private fun validateVersionedData(data: ThemePackageData) {
        if (!isSupportedVersion(data.version)) error("Unsupported theme package version")
        if (data.adaptive == true && data.version < ADAPTIVE_VERSION) {
            error("Adaptive theme packages require format v$ADAPTIVE_VERSION")
        }
        if (data.appearance != null && data.version < APPEARANCE_VERSION) {
            error("Appearance overlays require format v$APPEARANCE_VERSION")
        }
        val usesImmersiveHome = data.homeLayout == HomeLayout.IMMERSIVE.value ||
            data.light?.homeLayout == HomeLayout.IMMERSIVE.value ||
            data.dark?.homeLayout == HomeLayout.IMMERSIVE.value
        if (usesImmersiveHome && data.version < HOME_STATUS_VERSION) {
            error("Immersive home layouts require format v$HOME_STATUS_VERSION")
        }
        data.appearance?.let { appearance ->
            val appearanceJson = json.encodeToString(
                AppearanceOverlayData.serializer(),
                appearance,
            )
            AppearanceOverlayStore.parse(appearanceJson).getOrElse { failure ->
                error("Invalid appearance overlay: ${failure.message}")
            }
        }
    }

    private fun parseThemeZip(context: Context, zip: ZipInputStream): ImportedTheme {
        val state = ThemeZipScanState(context.cacheDir)
        try {
            val data = scanThemeEntries(zip, state)
            return if (data.adaptive == true) {
                resolveAdaptiveTheme(data, state)
            } else {
                resolveLegacyTheme(data, state)
            }
        } catch (e: Exception) {
            state.cleanup()
            throw e
        }
    }

    /** One streaming pass over the entry names, extracting every image it recognises. */
    private fun scanThemeEntries(
        zip: ZipInputStream,
        state: ThemeZipScanState,
    ): ThemePackageData {
        var entry: ZipEntry? = zip.nextEntry
        while (entry != null) {
            scanThemeEntry(entry.name, zip, state)
            zip.closeEntry()
            entry = zip.nextEntry
        }
        val text = state.themeText ?: error("theme.json is missing")
        val data = json.decodeFromString(ThemePackageData.serializer(), text)
        validateVersionedData(data)
        data.bottomBarIcons?.forEach { slot ->
            if (BottomBarIconSlot.fromKey(slot) != null &&
                !state.bottomBarIconPaths.containsKey(slot)
            ) {
                error("Bottom bar icon entry is missing")
            }
        }
        return data
    }

    private fun scanThemeEntry(
        name: String,
        zip: ZipInputStream,
        state: ThemeZipScanState,
    ) {
        when {
            name == THEME_ENTRY -> state.themeText =
                readLimited(zip).toString(Charsets.UTF_8)

            name == BACKGROUND_ENTRY -> {
                if (state.tempBackground != null) error("Duplicate background entry")
                state.tempBackground = readImageEntry(zip, "theme_import_bg_", state)
            }

            name == CARD_BACKGROUND_ENTRY -> {
                if (state.tempCardBackground != null) {
                    error("Duplicate card background entry")
                }
                state.tempCardBackground = readImageEntry(zip, "theme_import_card_", state)
            }

            name == BACKGROUND_LIGHT_ENTRY -> {
                if (state.lightBackground != null) error("Duplicate light background entry")
                state.lightBackground = readImageEntry(zip, "theme_import_bg_light_", state)
            }

            name == BACKGROUND_DARK_ENTRY -> {
                if (state.darkBackground != null) error("Duplicate dark background entry")
                state.darkBackground = readImageEntry(zip, "theme_import_bg_dark_", state)
            }

            name == CARD_BACKGROUND_LIGHT_ENTRY -> {
                if (state.lightCardBackground != null) {
                    error("Duplicate light card background entry")
                }
                state.lightCardBackground = readImageEntry(
                    zip,
                    "theme_import_card_light_",
                    state,
                )
            }

            name == CARD_BACKGROUND_DARK_ENTRY -> {
                if (state.darkCardBackground != null) {
                    error("Duplicate dark card background entry")
                }
                state.darkCardBackground = readImageEntry(
                    zip,
                    "theme_import_card_dark_",
                    state,
                )
            }

            name.startsWith(BOTTOM_BAR_ICON_ENTRY_PREFIX) -> {
                val slot = name.removePrefix(BOTTOM_BAR_ICON_ENTRY_PREFIX)
                if (BottomBarIconSlot.fromKey(slot) != null) {
                    if (state.bottomBarIconPaths.containsKey(slot)) {
                        error("Duplicate bottom bar icon entry")
                    }
                    state.bottomBarIconPaths[slot] =
                        readImageEntry(zip, "theme_import_bottom_bar_", state).absolutePath
                }
            }

            name.startsWith(CARD_STICKER_LIGHT_PREFIX) -> readStickerEntry(
                zip,
                name,
                state.lightStickers,
                state,
            )

            name.startsWith(CARD_STICKER_DARK_PREFIX) -> readStickerEntry(
                zip,
                name,
                state.darkStickers,
                state,
            )

            name.startsWith(CARD_STICKER_ENTRY_PREFIX) -> {
                val index = name.removePrefix(CARD_STICKER_ENTRY_PREFIX).toIntOrNull()
                if (index != null && index in 0 until HomeCardSticker.MAX_COUNT) {
                    if (state.tempStickers.containsKey(index)) {
                        error("Duplicate card sticker entry")
                    }
                    state.tempStickers[index] = readImageEntry(
                        zip,
                        "theme_import_sticker_",
                        state,
                    )
                }
            }
        }
    }

    private fun copyExtractedImage(
        input: InputStream,
        output: OutputStream,
        state: ThemeZipScanState,
    ) {
        val remaining = MAX_EXTRACTED_IMAGE_BYTES - state.extractedImageBytes
        if (remaining <= 0L) error("Theme package images are too large")
        state.extractedImageBytes += copyLimited(
            input = input,
            output = output,
            maxBytes = minOf(MAX_BACKGROUND_BYTES, remaining),
        )
    }

    private fun readImageEntry(
        zip: ZipInputStream,
        prefix: String,
        state: ThemeZipScanState,
    ): File {
        val file = File.createTempFile(prefix, ".tmp", state.cacheDir)
        file.outputStream().use { copyExtractedImage(zip, it, state) }
        return file
    }

    private fun readStickerEntry(
        zip: ZipInputStream,
        prefix: String,
        target: MutableMap<Int, File>,
        state: ThemeZipScanState,
    ) {
        val index = prefix.substringAfterLast('_').toIntOrNull()
        if (index != null && index in 0 until HomeCardSticker.MAX_COUNT) {
            if (target.containsKey(index)) error("Duplicate card sticker entry")
            target[index] = readImageEntry(zip, "theme_import_sticker_", state)
        }
    }

    /** v3 package: both halves carry their own images, the legacy set is dropped. */
    private fun resolveAdaptiveTheme(
        data: ThemePackageData,
        state: ThemeZipScanState,
    ): ImportedTheme {
        val lightData = data.light ?: error("Light variant is missing")
        val darkData = data.dark ?: error("Dark variant is missing")
        val light = resolveVariant(
            label = "Light",
            data = lightData,
            background = state.lightBackground,
            cardBackground = state.lightCardBackground,
            stickers = state.lightStickers,
        )
        val dark = resolveVariant(
            label = "Dark",
            data = darkData,
            background = state.darkBackground,
            cardBackground = state.darkCardBackground,
            stickers = state.darkStickers,
        )
        // Adaptive packages do not use the legacy single image set.
        state.tempBackground?.delete()
        state.tempBackground = null
        state.tempCardBackground?.delete()
        state.tempCardBackground = null
        state.tempStickers.forEach { (_, file) -> file.delete() }
        state.tempStickers.clear()
        state.bottomBarIconPaths.values.forEach { path ->
            validateImage(File(path), "Bottom bar icon is invalid")
        }
        return ImportedTheme(
            data = data.copy(
                light = light.data,
                dark = dark.data,
                hasBackground = null,
                hasCardBackground = null,
                homeCardStickerTransforms = null,
            ),
            bottomBarIconPaths = state.bottomBarIconPaths.toMap(),
            light = light,
            dark = dark,
        )
    }

    /** v1/v2 package, or a v3 package that does not use the adaptive fields. */
    private fun resolveLegacyTheme(
        data: ThemePackageData,
        state: ThemeZipScanState,
    ): ImportedTheme {
        state.lightBackground?.delete()
        state.lightBackground = null
        state.darkBackground?.delete()
        state.darkBackground = null
        state.lightCardBackground?.delete()
        state.lightCardBackground = null
        state.darkCardBackground?.delete()
        state.darkCardBackground = null
        state.lightStickers.forEach { (_, file) -> file.delete() }
        state.lightStickers.clear()
        state.darkStickers.forEach { (_, file) -> file.delete() }
        state.darkStickers.clear()

        val hasBackground = data.hasBackground ?: (state.tempBackground != null)
        val background = state.tempBackground
        if (hasBackground && background == null) error("Background image is missing")
        if (hasBackground && background != null) {
            validateImage(background, "Background image is invalid")
        }

        val hasCardBackground = data.hasCardBackground ?: (state.tempCardBackground != null)
        val cardBackground = state.tempCardBackground
        if (hasCardBackground && cardBackground == null) {
            error("Card background image is missing")
        }
        if (hasCardBackground && cardBackground != null) {
            validateImage(cardBackground, "Card background image is invalid")
        }

        state.tempStickers.forEach { (_, sticker) ->
            validateImage(sticker, "Card sticker image is invalid")
        }

        state.bottomBarIconPaths.values.forEach { path ->
            validateImage(File(path), "Bottom bar icon is invalid")
        }

        return ImportedTheme(
            data = data,
            backgroundPath = background?.takeIf { hasBackground }?.absolutePath,
            cardBackgroundPath = cardBackground?.takeIf { hasCardBackground }?.absolutePath,
            stickerPaths = stickerPaths(state.tempStickers),
            bottomBarIconPaths = state.bottomBarIconPaths.toMap(),
        )
    }

    /**
     * Validates one adaptive half and resolves `null` image flags from the extracted entries, so
     * the applied variant always knows whether it owns a background or clears it.
     */
    private fun resolveVariant(
        label: String,
        data: ThemeVariantData,
        background: File?,
        cardBackground: File?,
        stickers: MutableMap<Int, File>,
    ): ImportedThemeVariant {
        val hasBackground = data.hasBackground ?: (background != null)
        if (hasBackground && background == null) error("$label background image is missing")
        if (hasBackground && background != null) {
            validateImage(background, "$label background image is invalid")
        }
        val hasCardBackground = data.hasCardBackground ?: (cardBackground != null)
        if (hasCardBackground && cardBackground == null) {
            error("$label card background image is missing")
        }
        if (hasCardBackground && cardBackground != null) {
            validateImage(cardBackground, "$label card background image is invalid")
        }
        stickers.values.forEach { sticker ->
            validateImage(sticker, "$label card sticker image is invalid")
        }

        return ImportedThemeVariant(
            data = data.copy(
                hasBackground = hasBackground,
                hasCardBackground = hasCardBackground,
            ),
            backgroundPath = background?.takeIf { hasBackground }?.absolutePath,
            cardBackgroundPath = cardBackground?.takeIf { hasCardBackground }?.absolutePath,
            stickerPaths = stickerPaths(stickers),
        )
    }

    private fun stickerPaths(stickers: Map<Int, File>): List<String> =
        stickers.entries.sortedBy { it.key }.map { it.value.absolutePath }

    private fun validateImage(file: File, message: String) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error(message)
    }

    /**
     * Prevents encrypted packages above the shared 128 MB ceiling from being streamed.
     * One extra byte may be read so an exact-limit file can still reach EOF normally.
     */
    private class LimitedInputStream(
        private val input: InputStream,
        private val maxBytes: Long,
    ) : InputStream() {
        private var readBytes = 0L

        override fun read(): Int {
            if (readBytes >= maxBytes) {
                val extra = input.read()
                if (extra >= 0) throw IOException("Theme package is too large")
                return -1
            }
            val value = input.read()
            if (value >= 0) readBytes++
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (readBytes == maxBytes) {
                val extra = input.read()
                if (extra >= 0) throw IOException("Theme package is too large")
                return -1
            }
            val allowed = minOf(length.toLong(), maxBytes - readBytes + 1L).toInt()
            val count = input.read(buffer, offset, allowed)
            if (count > 0) {
                readBytes += count
                if (readBytes > maxBytes) throw IOException("Theme package is too large")
            }
            return count
        }

        override fun close() = input.close()
    }

    
    suspend fun validate(context: Context, uri: Uri): Result<ThemePackageData> = withContext(Dispatchers.IO) {
        import(context, uri).map { imported ->
            imported.temporaryFiles().forEach { path ->
                runCatching { File(path).delete() }
            }
            imported.data
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_JSON_BYTES) error("Theme package entry is too large")
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun copyLimited(input: InputStream, output: OutputStream, maxBytes: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) error("Theme package entry is too large")
            output.write(buffer, 0, read)
        }
        return total
    }
}

/**
 * Temporary files extracted while scanning one package. Kept outside the parser so the scan,
 * the image helpers and the two resolve paths can share it without passing a dozen locals.
 */
private class ThemeZipScanState(val cacheDir: File) {
    var themeText: String? = null
    var tempBackground: File? = null
    var tempCardBackground: File? = null
    var lightBackground: File? = null
    var lightCardBackground: File? = null
    var darkBackground: File? = null
    var darkCardBackground: File? = null
    val tempStickers = mutableMapOf<Int, File>()
    val lightStickers = mutableMapOf<Int, File>()
    val darkStickers = mutableMapOf<Int, File>()
    val bottomBarIconPaths = mutableMapOf<String, String>()
    var extractedImageBytes = 0L

    fun cleanup() {
        tempBackground?.delete()
        tempCardBackground?.delete()
        tempStickers.forEach { (_, file) -> file.delete() }
        lightBackground?.delete()
        lightCardBackground?.delete()
        darkBackground?.delete()
        darkCardBackground?.delete()
        lightStickers.forEach { (_, file) -> file.delete() }
        darkStickers.forEach { (_, file) -> file.delete() }
        bottomBarIconPaths.values.forEach { runCatching { File(it).delete() } }
    }
}
