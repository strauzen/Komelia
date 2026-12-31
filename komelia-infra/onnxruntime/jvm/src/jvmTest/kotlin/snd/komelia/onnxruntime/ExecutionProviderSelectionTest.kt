package snd.komelia.onnxruntime

import snd.komelia.onnxruntime.OnnxRuntimeExecutionProvider.CPU
import snd.komelia.onnxruntime.OnnxRuntimeExecutionProvider.CUDA
import snd.komelia.onnxruntime.OnnxRuntimeExecutionProvider.TENSOR_RT
import snd.komelia.onnxruntime.OnnxRuntimeExecutionProvider.WEBGPU
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class ExecutionProviderSelectionTest {
    private fun libs(cudaEp: Path? = null, trtEp: Path? = null) = OnnxRuntimeSharedLibraries.OrtLibraries(
        onnxruntime = Path.of("libonnxruntime.so"),
        sharedEp = Path.of("libonnxruntime_providers_shared.so"),
        directMl = null,
        cudaEp = cudaEp,
        trtEp = trtEp,
        rocmEp = null,
        rocmHipBlas = null,
    )

    private val cuda = Path.of("libonnxruntime_providers_cuda.so")
    private val trt = Path.of("libonnxruntime_providers_tensorrt.so")

    @Test
    fun overrideCpuWinsOverEverything() =
        assertEquals(CPU, selectExecutionProvider(libs(cudaEp = cuda), "CPU"))

    @Test
    fun overrideIsCaseInsensitive() =
        assertEquals(CPU, selectExecutionProvider(libs(), "cpu"))

    @Test
    fun trtAndCudaChooseTensorRt() =
        assertEquals(TENSOR_RT, selectExecutionProvider(libs(cudaEp = cuda, trtEp = trt), null))

    @Test
    fun cudaLibsChooseCuda() =
        assertEquals(CUDA, selectExecutionProvider(libs(cudaEp = cuda), null))

    @Test
    fun noOverrideNoGpuLibsKeepsWebGpu() =
        assertEquals(WEBGPU, selectExecutionProvider(libs(), null))
}
