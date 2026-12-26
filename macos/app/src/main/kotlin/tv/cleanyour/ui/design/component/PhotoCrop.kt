package tv.cleanyour.ui.design.component

import androidx.compose.ui.graphics.ImageBitmap

fun interface PhotoPicker { fun pick(onPicked: (String) -> Unit) }

/** Desktop photo picker/crop bridge: opens the chosen image and hands the raw JPEG back. */
@androidx.compose.runtime.Composable
fun PhotoCropDialog(uri: String, outline: TvLook?, startDim: Int, onDone: (ByteArray, Int) -> Unit, onCancel: () -> Unit, after: String? = null) {
    val image: ImageBitmap? = tv.cleanyour.macos.res.decodeImageFile(uri, 1600)
    if (image == null) { onCancel(); return }
    val bytes = runCatching { java.io.File(uri).readBytes() }.getOrNull()
    if (bytes != null && bytes.size <= 2 * 1024 * 1024) onDone(bytes, startDim) else onCancel()
}
