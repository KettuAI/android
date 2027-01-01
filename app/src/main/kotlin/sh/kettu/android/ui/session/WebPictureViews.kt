package sh.kettu.android.ui.session

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Scale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.WebPictures
import sh.kettu.android.app.lostComputer
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.kettuPressScale
import sh.kettu.android.ui.common.webPicturesOf
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.AddressRisk
import sh.kettu.kit.model.AgentEntry
import sh.kettu.kit.model.FilePath
import sh.kettu.kit.model.RemoteImageFailure
import sh.kettu.kit.model.WebPicture
import java.net.URLDecoder

private val PICTURE_SHAPE = RoundedCornerShape(12.dp)
private const val LARGEST_WIDTH_DP = 600f
private const val LARGEST_HEIGHT_DP = 360f

/** Where a reply's pictures belong, and what opens from them. */
internal class WebPictureScope(
    val host: HostModel,
    val sessionId: String,
    val pictures: WebPictures,
    val isOnline: Boolean,
    /**
     * The reply's text is still being written. Nothing is asked for until it is done, as an address
     * being written says only part of what it holds.
     */
    val writing: Boolean,
    /** The addresses of all pictures of the reply, in its order. */
    val addresses: List<String>,
    val openLink: (String) -> Unit,
    val openImage: (ConversationImage, ByteArray?) -> Unit,
)

/** Its site, for a sentence: a long one is cut at its start, since its end says whose it is. */
private val WebPicture.site: String
    get() = if (host.length > 48) "…" + host.takeLast(47) else host

/**
 * The kept copy as the viewer shows it, named after the file in its address, or after what the reply
 * calls it.
 */
private fun WebPicture.image(copy: WebPictures.State.Saved): ConversationImage.Web {
    val named = runCatching { URLDecoder.decode(file.replace("+", "%2B"), "UTF-8") }.getOrDefault(file)
    val title = if (FilePath.isImage(named)) {
        named
    } else {
        alt.ifEmpty { site } + "." + copy.mimeType.substringAfter('/').substringBefore('+').replace("jpeg", "jpg")
    }
    return ConversationImage.Web(hash = copy.hash, mimeType = copy.mimeType, title = title)
}

/** The pictures from the web a reply shows, as far as the computer has them, for the viewer. */
internal fun WebPictures.shownIn(entry: AgentEntry): List<ConversationImage.Web> =
    webPicturesOf(entry.markdown).mapNotNull { picture ->
        (this[picture.address] as? WebPictures.State.Saved)?.let(picture::image)
    }

/** The pictures on the web that a passage of a reply shows, one under another. */
@Composable
internal fun WebPicturesView(pictures: List<WebPicture>, scope: WebPictureScope) {
    DisableSelection {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            pictures.forEach { WebPictureView(it, scope) }
        }
    }
}

/**
 * A picture on the web. It loads by itself once its reply is near the screen. One whose address seems
 * to carry something waits for the user instead, and so do those past the first many of a reply.
 */
@Composable
private fun WebPictureView(picture: WebPicture, scope: WebPictureScope) {
    val app = scope.host.app
    val letsAll = showsRiskyPictures(app)
    val risk = remember(picture.address) { AddressRisk.of(picture.address) }
    val state = scope.pictures[picture.address]
    val ready = scope.isOnline && !scope.writing

    fun loadsItself(wait: WebPictures.Wait?) =
        wait != WebPictures.Wait.USER && (letsAll || (wait == null && risk == null))

    LaunchedEffect(picture.address, state, ready, letsAll) {
        if (!ready) return@LaunchedEffect
        when {
            state == null -> scope.pictures.find(picture.address)
            state is WebPictures.State.Idle && loadsItself(state.wait) ->
                if (letsAll || picture.address in WebPicture.first(scope.addresses)) {
                    scope.pictures.load(picture.address)
                } else {
                    scope.pictures.hold(picture.address)
                }
        }
    }

    when (state) {
        is WebPictures.State.Saved -> LoadedWebPicture(picture, state, scope)
        WebPictures.State.Unavailable -> WebPictureLink(picture, scope)
        is WebPictures.State.Failed -> WebPictureFrame(
            picture = picture,
            scope = scope,
            title = KettuStrings.t("The picture did not load"),
            detail = failureWords(state),
            warns = true,
        ) {
            FrameButton(KettuStrings.t("Try again"), enabled = scope.isOnline) { scope.pictures.load(picture.address) }
            FrameButton(KettuStrings.t("Open link")) { scope.openLink(picture.address) }
        }
        is WebPictures.State.Idle -> if (loadsItself(state.wait)) {
            ComingWebPicture(picture, scope, stop = null)
        } else {
            HeldWebPicture(picture, scope, state.wait, risk.takeUnless { letsAll }) {
                app?.setShowsRiskyPictures(true)
                app?.showToast(
                    message = KettuStrings.t("From now on everything is shown without asking"),
                    actionLabel = KettuStrings.t("Undo"),
                    onAction = { app.setShowsRiskyPictures(false) },
                )
            }
        }
        WebPictures.State.Loading -> ComingWebPicture(picture, scope) { scope.pictures.cancel(picture.address) }
        null -> ComingWebPicture(picture, scope, stop = null)
    }
}

@Composable
private fun showsRiskyPictures(app: AppModel?): Boolean {
    if (app == null) return false
    val shows = remember(app) { app.state.map { it.showsRiskyPictures }.distinctUntilChanged() }
    return shows.collectAsState(app.state.value.showsRiskyPictures).value
}

private fun failureWords(failed: WebPictures.State.Failed): String = when (failed.reason) {
    RemoteImageFailure.STATUS -> when (val status = failed.status) {
        null -> KettuStrings.t("The site can't be reached")
        404, 410 -> KettuStrings.tf("The picture is gone (%@)", status.toString())
        401, 403 -> KettuStrings.tf("The site does not allow it (%@)", status.toString())
        else -> KettuStrings.tf("The site had an error (%@)", status.toString())
    }
    RemoteImageFailure.TIMEOUT -> KettuStrings.t("No answer after 15 seconds")
    RemoteImageFailure.TOO_LARGE -> KettuStrings.t("The picture is too large")
    RemoteImageFailure.UNSUPPORTED -> KettuStrings.t("It is not a picture Kettu can show")
    RemoteImageFailure.UNREACHABLE -> KettuStrings.t("The site can't be reached")
    RemoteImageFailure.REFUSED -> KettuStrings.t("The address is not on the public web")
    RemoteImageFailure.STORAGE -> KettuStrings.t("It could not be saved on the computer")
}

/** What a computer with an older Kettu leaves of a picture. */
@Composable
private fun WebPictureLink(picture: WebPicture, scope: WebPictureScope) {
    Text(
        text = picture.alt.ifEmpty { picture.site },
        style = KettuType.body.copy(fontSize = 16.sp, textDecoration = TextDecoration.Underline),
        color = Palette.colors.ink,
        modifier = Modifier.clickable(role = Role.Button) { scope.openLink(picture.address) },
    )
}

/** What a long press on a picture or its frame offers. */
@Composable
private fun WebPictureMenu(at: Offset?, picture: WebPicture, scope: WebPictureScope, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val density = LocalDensity.current
    val colors = Palette.colors
    // Opened below its anchor, so the offset counts from the anchor's end.
    Box(
        modifier = Modifier.padding(
            start = with(density) { (at?.x ?: 0f).coerceAtLeast(0f).toDp() },
            top = with(density) { (at?.y ?: 0f).coerceAtLeast(0f).toDp() },
        ),
    ) {
        DropdownMenu(expanded = at != null, onDismissRequest = onDismiss, offset = DpOffset(0.dp, 4.dp)) {
            DropdownMenuItem(
                text = { Text(KettuStrings.t("Open link"), style = KettuType.body, color = colors.ink) },
                leadingIcon = { KettuIconView(icon = KettuIcon.External, size = 18.dp, tint = colors.iconInk) },
                onClick = {
                    onDismiss()
                    scope.openLink(picture.address)
                },
            )
            DropdownMenuItem(
                text = { Text(KettuStrings.t("Copy picture address"), style = KettuType.body, color = colors.ink) },
                leadingIcon = { KettuIconView(icon = KettuIcon.Copy, size = 18.dp, tint = colors.iconInk) },
                onClick = {
                    onDismiss()
                    clipboard.setText(AnnotatedString(picture.address))
                    scope.host.app?.showToast(KettuStrings.t("Copied"))
                },
            )
        }
    }
}

@Composable
private fun FrameButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .kettuPressScale(pressedScale = 0.97f, enabled = enabled)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(colors.card)
            .border(0.5.dp, colors.lineStrong, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = KettuType.button.copy(fontSize = 14.sp), color = colors.ink, maxLines = 1)
    }
}

/** The frame of a picture that is not there: what about it, and what can be done. */
@Composable
private fun WebPictureFrame(
    picture: WebPicture,
    scope: WebPictureScope,
    title: String,
    detail: String? = null,
    warns: Boolean = false,
    risk: AddressRisk? = null,
    spins: Boolean = false,
    /** How much of the words and the buttons shows; they keep their room. */
    shown: Float = 1f,
    actions: @Composable () -> Unit,
) {
    val colors = Palette.colors
    var showsAddress by remember { mutableStateOf(false) }
    var menuAt by remember { mutableStateOf<Offset?>(null) }

    Column(
        modifier = Modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 132.dp)
                .clip(PICTURE_SHAPE)
                .background(colors.subtle)
                .border(0.5.dp, colors.line, PICTURE_SHAPE)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { menuAt = it }) },
        ) {
            WebPictureMenu(menuAt, picture, scope) { menuAt = null }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .alpha(shown)
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (warns) KettuIconView(icon = KettuIcon.Alert, size = 16.dp, tint = colors.warning)
                    if (spins) DotMatrix(size = 13.dp, color = colors.fox, animated = shown > 0f)
                    Text(
                        text = title,
                        style = KettuType.rowTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                        color = colors.ink,
                        textAlign = TextAlign.Center,
                    )
                }
                if (detail != null) {
                    Text(
                        text = detail,
                        style = KettuType.facts.copy(fontSize = 13.sp, lineHeight = 18.5.sp),
                        color = colors.ink2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                FlowRow(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { actions() }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val address = picture.address.substringAfter("://")
            Text(
                text = if (picture.alt.isEmpty()) address else "${picture.alt} · $address",
                style = KettuType.tag.copy(fontSize = 12.5.sp),
                color = colors.threadFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (risk != null) {
                Text(
                    text = KettuStrings.t("View address"),
                    style = KettuType.tag.copy(fontSize = 12.5.sp, textDecoration = TextDecoration.Underline),
                    color = colors.ink2,
                    maxLines = 1,
                    // Easier to hit than its line is high, without moving what is below it.
                    modifier = Modifier
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val more = 10.dp.roundToPx()
                            layout(placeable.width, placeable.height - 2 * more) { placeable.place(0, -more) }
                        }
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button) { showsAddress = true }
                        .padding(vertical = 10.dp),
                )
            }
        }
    }
    if (showsAddress && risk != null) {
        RiskyAddressSheet(picture.address, risk, onDismiss = { showsAddress = false })
    }
}

/** On its way, or about to be. Nothing shows at first, so a quick one does not flash. */
@Composable
private fun ComingWebPicture(picture: WebPicture, scope: WebPictureScope, stop: (() -> Unit)?) {
    var late by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(if (late) 1f else 0f, tween(200), label = "coming-picture")
    LaunchedEffect(Unit) {
        delay(300)
        late = true
    }
    WebPictureFrame(
        picture = picture,
        scope = scope,
        title = KettuStrings.t(if (scope.isOnline) "Loading…" else "Computer is offline"),
        spins = scope.isOnline,
        shown = shown,
    ) {
        if (stop != null && scope.isOnline) FrameButton(KettuStrings.t("Cancel"), enabled = late, onClick = stop)
    }
}

/** One that waits for the user, with the reason, so it does not read as broken. */
@Composable
private fun HeldWebPicture(
    picture: WebPicture,
    scope: WebPictureScope,
    wait: WebPictures.Wait?,
    risk: AddressRisk?,
    allow: () -> Unit,
) {
    val many = wait == WebPictures.Wait.MANY && risk == null
    val others = remember(many, scope.addresses) {
        if (!many) return@remember emptyList()
        val first = WebPicture.first(scope.addresses)
        scope.addresses.distinct().filter { it !in first && AddressRisk.of(it) == null }
    }
    val rest = others.filter { address ->
        scope.pictures[address].let { it == null || it == WebPictures.State.Idle(WebPictures.Wait.MANY) }
    }
    WebPictureFrame(
        picture = picture,
        scope = scope,
        title = KettuStrings.t("This picture is not shown yet"),
        detail = when (risk?.kind) {
            AddressRisk.Kind.SECRET -> KettuStrings.tf(
                "Its address seems to carry a key. Showing it sends the key to %@",
                picture.site,
            )
            AddressRisk.Kind.LONG -> KettuStrings.tf(
                "Its address carries %lld characters of text. Showing it sends them to %@",
                risk.length,
                picture.site,
            )
            null -> if (many) {
                KettuStrings.tf("This reply has more than %lld pictures, so the rest wait", WebPicture.PER_REPLY)
            } else {
                null
            }
        },
        warns = risk?.kind == AddressRisk.Kind.SECRET,
        risk = risk,
    ) {
        FrameButton(
            text = if (rest.size > 1) {
                KettuStrings.tf("Show the other %lld", rest.size)
            } else {
                KettuStrings.t("Show this picture")
            },
            enabled = scope.isOnline,
        ) {
            scope.pictures.load(picture.address)
            rest.forEach(scope.pictures::load)
        }
        if (risk != null || many) FrameButton(KettuStrings.t("Always show"), enabled = scope.isOnline, onClick = allow)
    }
}

/** The whole address, with what it seems to carry written out and marked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RiskyAddressSheet(address: String, risk: AddressRisk, onDismiss: () -> Unit) {
    val colors = Palette.colors
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val mark = SpanStyle(color = colors.ink, background = colors.warning.copy(alpha = 0.26f))
    val marked = remember(address, risk, mark) {
        val (before, part, after) = risk.partsOf(address)
        buildAnnotatedString {
            append(before)
            withStyle(mark) { append(part) }
            append(after)
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = KettuStrings.t("Picture address"),
                style = KettuType.navTitle,
                color = colors.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            SelectionContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .clip(PICTURE_SHAPE)
                    .background(colors.codeBlock)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(text = marked, style = KettuType.code.copy(lineHeight = 20.sp), color = colors.ink2)
            }
            KettuButton(
                text = KettuStrings.t(if (copied) "Copied" else "Copy address"),
                onClick = {
                    clipboard.setText(AnnotatedString(address))
                    copied = true
                },
                style = KettuButtonStyle.Subtle,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** A picture that came, with what the reply calls it, its size and its site under it. */
@Composable
private fun LoadedWebPicture(picture: WebPicture, copy: WebPictures.State.Saved, scope: WebPictureScope) {
    val colors = Palette.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val image = remember(picture, copy) { picture.image(copy) }
    val cacheKey = imageBlobCacheKey(scope.host.id, scope.sessionId, copy.hash)
    var bytes by remember(cacheKey) { mutableStateOf(sessionBlobCache.get(cacheKey)) }
    var pixels by remember(cacheKey) {
        mutableStateOf(if (copy.width != null && copy.height != null) IntSize(copy.width, copy.height) else null)
    }
    var menuAt by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(cacheKey, scope.isOnline) {
        try {
            val read = bytes ?: if (scope.isOnline) {
                loadConversationImageBytes(host = scope.host, sessionId = scope.sessionId, image = image)
            } else {
                return@LaunchedEffect
            }
            if (pixels == null) pixels = withContext(Dispatchers.Default) { pixelsOf(read) }
            if (pixels == null) scope.pictures.drop(picture.address, broken = true) else bytes = read
        } catch (error: CancellationException) {
            throw error
        } catch (error: HostRpcException) {
            // Its file is gone, so it waits for the user again. One whose computer went away is read
            // again once that is back.
            if (!error.lostComputer) scope.pictures.drop(picture.address, broken = false)
        } catch (_: Exception) {
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints {
            val size = pixels ?: IntSize(220, 160)
            val most = minOf(maxWidth.value, LARGEST_WIDTH_DP)
            val scale = minOf(1f, most / size.width, LARGEST_HEIGHT_DP / size.height)
            val width = (size.width * scale).coerceAtLeast(1f).dp
            val height = (size.height * scale).coerceAtLeast(1f).dp
            val loaded = bytes
            Box(
                modifier = Modifier
                    .width(width)
                    .aspectRatio(width / height)
                    .clip(PICTURE_SHAPE)
                    .background(colors.subtle)
                    .semantics {
                        role = Role.Button
                        contentDescription = picture.alt.ifEmpty { image.title.orEmpty() }
                    }
                    .pointerInput(image, loaded != null) {
                        detectTapGestures(
                            onLongPress = { menuAt = it },
                            onTap = { if (loaded != null) scope.openImage(image, loaded) },
                        )
                    },
            ) {
                WebPictureMenu(menuAt, picture, scope) { menuAt = null }
                if (loaded != null) {
                    val request = remember(context, cacheKey, width, height) {
                        with(density) {
                            ImageRequest.Builder(context)
                                .data(loaded)
                                .memoryCacheKey("web:$cacheKey:${width.roundToPx()}x${height.roundToPx()}")
                                .size(width.roundToPx().coerceAtLeast(1), height.roundToPx().coerceAtLeast(1))
                                .scale(Scale.FIT)
                                .crossfade(false)
                                .build()
                        }
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        onError = { scope.pictures.drop(picture.address, broken = true) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        WebPictureCaption(picture, pixels)
    }
}

/** What the reply calls it comes before its size where not all of it fits. */
@Composable
private fun WebPictureCaption(picture: WebPicture, pixels: IntSize?) {
    val style = KettuType.tag.copy(fontSize = 12.5.sp)
    val color = Palette.colors.threadFaint
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val room = constraints.maxWidth
        val all = listOfNotNull(pixels?.let { "${it.width} × ${it.height}" }, picture.site).joinToString(" · ")
        val before = if (picture.alt.isEmpty()) "" else " · "
        val fits = remember(all, picture.alt, room, style) {
            measurer.measure(picture.alt + before + all, style, softWrap = false, maxLines = 1).size.width <= room
        }
        Row {
            if (picture.alt.isNotEmpty()) {
                Text(
                    text = picture.alt,
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Text(
                text = before + if (fits) all else picture.site,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun pixelsOf(bytes: ByteArray): IntSize? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    return if (options.outWidth > 0 && options.outHeight > 0) IntSize(options.outWidth, options.outHeight) else null
}
