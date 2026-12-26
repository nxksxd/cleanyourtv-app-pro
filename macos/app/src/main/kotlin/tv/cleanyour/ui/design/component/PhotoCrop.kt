package tv.cleanyour.ui.design.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.awt.image.BufferedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.cleanyour.macos.res.stringResource
import tv.cleanyour.ui.design.R
import tv.cleanyour.ui.design.theme.CytTheme

/** Desktop photo picker: a file dialog returns the chosen image's path. */
fun interface PhotoPicker { fun pick(onPicked: (String) -> Unit) }

@Composable
fun PhotoCropDialog(uri: String, outline: TvLook?, startDim: Int, onDone: (ByteArray, Int) -> Unit, onCancel: () -> Unit, after: String? = null) {
    var photo by remember(uri) { mutableStateOf<BufferedImage?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    LaunchedEffect(uri) {
        val b = withContext(Dispatchers.IO) { OwnPhoto.decode(uri) }
        if (b == null) failed = true else photo = b
    }
    val scope = rememberCoroutineScope()
    Dialog(onCancel, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(CytTheme.colors.bg).verticalScroll(rememberScrollState()).padding(20.dp)) {
            val p = photo
            when {
                failed -> {
                    CropCancel(onCancel)
                    SheetHeader(stringResource(R.string.cyt_photo_title))
                    LookBody(stringResource(R.string.cyt_photo_unreadable), Modifier.padding(top = 12.dp))
                }
                p != null -> {
                    val image = remember(p) { p.toComposeImageBitmap() }
                    var tooBig by remember { mutableStateOf(false) }
                    PhotoCropContent(image, p, outline, startDim, if (tooBig) stringResource(R.string.cyt_photo_too_big) else null, onUse = { zoom, panX, panY, dim ->
                        scope.launch {
                            val bytes = withContext(Dispatchers.Default) { OwnPhoto.make(p, OwnPhoto.crop(p.width, p.height, zoom, panX, panY)) }
                            if (bytes == null) tooBig = true else onDone(bytes, dim)
                        }
                    }, onCancel = onCancel, after = after)
                }
                else -> {
                    CropCancel(onCancel)
                    SheetHeader(stringResource(R.string.cyt_photo_title))
                }
            }
        }
    }
}

/** The frame, the dim slider and the buttons; zoom 1..4 over the cover crop, pan as fractions of free room. */
@Composable
fun PhotoCropContent(
    photo: ImageBitmap,
    source: BufferedImage? = null,
    outline: TvLook?,
    startDim: Int,
    problem: String?,
    onUse: (zoom: Float, panX: Float, panY: Float, dim: Int) -> Unit,
    onCancel: () -> Unit,
    after: String? = null,
) {
    val srcW = source?.width ?: photo.width
    val srcH = source?.height ?: photo.height
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var dim by remember { mutableIntStateOf(startDim.coerceIn(0, 60)) }
    CropCancel(onCancel)
    SheetHeader(stringResource(R.string.cyt_photo_title), subtitle = stringResource(R.string.cyt_photo_body))
    val frameDescription = stringResource(R.string.cyt_photo_frame_cd)
    BoxWithConstraints(
        Modifier.padding(top = 16.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(CytTheme.shapes.medium).background(Color.Black)
            .semantics { contentDescription = frameDescription },
    ) {
        val frameW = constraints.maxWidth.toFloat()
        Canvas(
            Modifier.fillMaxSize().pointerInput(photo) {
                detectTransformGestures { _, pan, z, _ ->
                    zoom = (zoom * z).coerceIn(1f, 4f)
                    val r = OwnPhoto.crop(srcW, srcH, zoom, 0f, 0f)
                    val k = frameW / r.width().coerceAtLeast(1)
                    val roomX = (srcW - r.width()) / 2f
                    val roomY = (srcH - r.height()) / 2f
                    if (roomX > 0f) panX = (panX - pan.x / k / roomX).coerceIn(-1f, 1f)
                    if (roomY > 0f) panY = (panY - pan.y / k / roomY).coerceIn(-1f, 1f)
                }
            },
        ) {
            val r = OwnPhoto.crop(srcW, srcH, zoom, panX, panY)
            val sx = photo.width.toFloat() / srcW
            val sy = photo.height.toFloat() / srcH
            drawImage(
                photo,
                IntOffset((r.left * sx).toInt(), (r.top * sy).toInt()),
                IntSize((r.width() * sx).toInt().coerceAtLeast(1), (r.height() * sy).toInt().coerceAtLeast(1)),
                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            )
        }
        if (outline != null) {
            TvPreview(outline.copy(background = Color.Transparent, picture = null, dim = dim, sky = 0), "")
        }
    }
    val dimLine = lookMsg(R.string.cyt_photo_dim, "dim" to dim)
    LookBody(dimLine, Modifier.padding(top = 16.dp, start = 4.dp))
    CytSlider(dim, { dim = it }, 0..60, 10, stringResource(R.string.cyt_photo_dim_cd), lookMsg(R.string.cyt_look_percent_cd, "value" to dim))
    problem?.let { LookBody(it, Modifier.padding(top = 8.dp, start = 4.dp), color = CytTheme.colors.warning) }
    PrimaryButton(stringResource(R.string.cyt_photo_use), { onUse(zoom, panX, panY, dim) }, Modifier.padding(top = 16.dp), guardObscured = false)
    LookBody(after ?: stringResource(R.string.cyt_photo_after), Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp))
}

@Composable
private fun CropCancel(onCancel: () -> Unit) {
    Box(Modifier.fillMaxWidth()) { TertiaryButton(stringResource(R.string.cyt_cancel), onCancel, Modifier.align(Alignment.CenterStart), quiet = true) }
}
