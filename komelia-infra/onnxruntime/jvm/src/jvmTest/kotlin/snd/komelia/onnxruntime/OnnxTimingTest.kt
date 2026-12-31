package snd.komelia.onnxruntime

import dev.dirs.ProjectDirectories
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import snd.komelia.image.ImageFormat
import snd.komelia.image.KomeliaImage
import snd.komelia.image.VipsBackedImage
import snd.komelia.image.VipsImage
import snd.komelia.image.VipsSharedLibraries
import snd.komelia.onnxruntime.OnnxRuntimeExecutionProvider.CPU
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

// same location as AppDirectories in komelia-domain:core (not a dependency of this module)
private val komeliaDataDir by lazy {
    Path(ProjectDirectories.from("io.github.snd-r.komelia", "", "Komelia").dataDir)
}

internal fun missingModelPaths(onnxDir: Path): List<Path> {
    val upscalers = onnxDir.resolve("mangajanai")
    val detector = onnxDir.resolve("panels/rf-detr-med.onnx")
    val hasUpscalers = upscalers.isDirectory() && upscalers.listDirectoryEntries("*.onnx").isNotEmpty()
    return listOfNotNull(upscalers.takeUnless { hasUpscalers }, detector.takeUnless { it.exists() })
}

class OnnxTimingTest {

    @Test
    fun skipsWhenModelsMissing() {
        val dir = createTempDirectory()
        try {
            val upscalers = dir.resolve("mangajanai")
            val detector = dir.resolve("panels/rf-detr-med.onnx")
            assertEquals(listOf(upscalers, detector), missingModelPaths(dir))

            upscalers.createDirectories().resolve("model.onnx").createFile()
            detector.parent.createDirectories()
            detector.createFile()
            assertEquals(emptyList(), missingModelPaths(dir))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun timesUpscaleAndDetectOnCpu() {
        val onnxDir = komeliaDataDir.resolve("onnx")
        val missing = missingModelPaths(onnxDir)
        assumeOrSkip(missing.isEmpty(), "missing ${missing.joinToString()}: download the models from Komelia's settings")
        val pagesDir = System.getProperty("komelia.bench.pages")
        assumeOrSkip(pagesDir != null, "no sample pages: pass -Pkomelia.bench.pages=<dir>")
        val pages = Path(pagesDir!!).listDirectoryEntries()
            .filter { it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp", "avif", "jxl") }
            .sorted()
        assertTrue(pages.isNotEmpty(), "no images in $pagesDir")

        VipsSharedLibraries.load()
        OnnxRuntimeSharedLibraries.load()
        val ortDataDir = komeliaDataDir.resolve("onnxruntime/data").createDirectories()
        val ort = JvmOnnxRuntime.create(ortDataDir.toString())
        val upscaler = JvmOnnxRuntimeUpscaler.create(ort)
        upscaler.setExecutionProvider(CPU, 0)
        upscaler.setTileSize(512) // the app's default setting
        val detectorModel = onnxDir.resolve("panels/rf-detr-med.onnx")
        val detector = JvmOnnxRuntimeRfDetr.create(ort)
        detector.setExecutionProvider(CPU, 0)
        detector.setModelPath(detectorModel.toString())

        val lines = mutableListOf<String>()
        val upscaleTimes = mutableMapOf<String, MutableList<Long>>()
        val detectTimes = mutableListOf<Long>()
        var currentModel: Path? = null

        pages.forEach { page ->
            VipsBackedImage(VipsImage.decodeFromFile(page.toString(), null)).use { image ->
                val model = upscaleModel(onnxDir.resolve("mangajanai"), image)
                // warm up whenever a session has to be (re)loaded, so load time is not measured
                if (model != currentModel) {
                    upscaler.setModelPath(model.toString())
                    upscaler.upscale(image).close()
                    if (currentModel == null) detector.detect(image)
                    currentModel = model
                }

                val (upscaled, upscaleTime) = measureTimedValue { upscaler.upscale(image) }
                upscaled.use {
                    assertTrue(it.width > image.width && it.height > image.height, "$page was not upscaled")
                }
                val detectTime = measureTime { detector.detect(image) }

                upscaleTimes.getOrPut(model.name) { mutableListOf() }.add(upscaleTime.inWholeMilliseconds)
                detectTimes.add(detectTime.inWholeMilliseconds)
                lines.add(
                    "${page.name} ${image.width}x${image.height} " +
                            "upscale=${upscaleTime.inWholeMilliseconds} detect=${detectTime.inWholeMilliseconds}"
                )
            }
        }

        upscaleTimes.forEach { (model, times) -> lines.add("median $model upscale=${median(times)}") }
        lines.add("median ${detectorModel.name} detect=${median(detectTimes)}")

        val report = Path("build/reports/onnx-timing.txt")
        report.parent.createDirectories()
        report.writeText(lines.joinToString("\n", postfix = "\n"))
        println(lines.joinToString("\n"))
    }

    private fun assumeOrSkip(condition: Boolean, message: String) {
        if (!condition) println("SKIPPED: $message")
        assumeTrue(message, condition)
    }

    private fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    }

    // model choice copied from DesktopOnnxRuntimeUpscaler in komelia-domain:core
    private fun upscaleModel(dir: Path, image: KomeliaImage): Path {
        if (image.type == ImageFormat.GRAYSCALE_8 || isRgbaGrayscale(image)) {
            return dir.resolve(
                when (image.height) {
                    in 0..1250 -> "2x_MangaJaNai_1200p_V1_ESRGAN_70k.onnx"
                    in 1251..1350 -> "2x_MangaJaNai_1300p_V1_ESRGAN_75k.onnx"
                    in 1351..1450 -> "2x_MangaJaNai_1400p_V1_ESRGAN_70k.onnx"
                    in 1451..1550 -> "2x_MangaJaNai_1500p_V1_ESRGAN_90k.onnx"
                    in 1551..1760 -> "2x_MangaJaNai_1600p_V1_ESRGAN_90k.onnx"
                    in 1761..1984 -> "2x_MangaJaNai_1920p_V1_ESRGAN_70k.onnx"
                    else -> "2x_MangaJaNai_2048p_V1_ESRGAN_95k.onnx"
                }
            )
        }
        val illustration2x = dir.resolve("2x_IllustrationJaNai_V1_ESRGAN_120k.onnx")
        return if (illustration2x.exists()) illustration2x
        else dir.resolve("4x_IllustrationJaNai_V1_ESRGAN_135k.onnx")
    }

    private fun isRgbaGrayscale(image: KomeliaImage): Boolean {
        val rgba = runBlocking {
            image.shrink(ceil(minOf(image.width, image.height) / 64.0)).use { it.getBytes() }
        }
        val pixels = rgba.size / 4
        val gray = (0 until pixels).count { pixel ->
            val rgb = rgba.slice(pixel * 4 until pixel * 4 + 3)
            rgb.max() - rgb.min() < 20
        }
        return pixels - gray < pixels / 10
    }
}
