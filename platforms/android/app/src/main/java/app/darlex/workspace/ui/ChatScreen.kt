@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.darlex.workspace.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.darlex.workspace.BrowserAgentStatus
import app.darlex.workspace.BrowserAgentUi
import app.darlex.workspace.BrowserCard
import app.darlex.workspace.BrowserTaskKind
import app.darlex.workspace.BrowserUrlGuard
import app.darlex.workspace.PermissionKind
import app.darlex.workspace.DarlexMessage
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.HomeGreetings
import app.darlex.workspace.MessageSource
import app.darlex.workspace.SourcesExtractor
import app.darlex.workspace.Theme
import app.darlex.workspace.Tools
import app.darlex.workspace.WeatherEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import androidx.core.content.ContextCompat
import java.io.File
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import app.darlex.workspace.BubbleColors
import app.darlex.workspace.ReplyLogic
import app.darlex.workspace.ReplyTarget
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.delay

@Composable
fun ChatScreen(
    vm: DarlexViewModel,
    ui: DarlexUiState,
    voice: VoiceController,
    voiceTrigger: Int = 0,
    onOpenPlus: () -> Unit = {},
    plusOpen: Boolean = false
) {
    val pal = LocalPal.current
    val settings = ui.store.settings
    val msgs = vm.messages(ui)
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    val swipeScope = rememberCoroutineScope()
    var imageView by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingCode by remember { mutableStateOf<Pair<String, String>?>(null) }
    // v3.0.0 — swipe-to-reply: one hoisted "Select text" target and a brief highlight flash when a
    // quote chip jumps to the original message.
    var selectIndex by remember { mutableStateOf(-1) }
    var highlight by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    val jumpToMessage: (Int) -> Unit = { target ->
        if (target in msgs.indices) {
            swipeScope.launch {
                try { listState.animateScrollToItem(target) } catch (_: Exception) {}
                highlight = target to System.nanoTime()
                delay(950)
                highlight = null
            }
        }
    }
    // v3.2.0 — the message-actions bottom sheet was removed. Holding down a
    // message card now simply opts that message into text selection (SelectionContainer);
    // swipe-to-reply and the subtle inline icons under AI replies stay untouched.
    val haptic = LocalHapticFeedback.current
    val toggleSelectMessage: (Int) -> Unit = { idx ->
        try { haptic.performHapticFeedback(HapticFeedbackType.LongPress) } catch (_: Throwable) {}
        TaskSoundController.play(ctx, TaskSoundEvent.TAP)
        selectIndex = if (selectIndex == idx) -1 else idx
    }

    // v2.3.3 — in-app voice-to-text (SpeechRecognizer; the app draws its own voice UI,
    // no external RecognizerIntent dialog). The final transcript is appended to the draft.
    val speech = rememberSpeechInputController()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val latestDraft by rememberUpdatedState(ui.draft)
    // v2.9.0 — Settings → Voice: speech-to-text input can be switched off and voice input can
    // auto-send the finished message.
    val latestVoiceInput by rememberUpdatedState(settings.voiceInput)
    val latestVoiceAutoSend by rememberUpdatedState(settings.voiceAutoSend)

    // v2.9.3 — the keyboard never opens by itself. Focus is only given by tapping the message
    // field; leaving Chat, starting / switching chats, sending, tapping the empty chat area and
    // backgrounding the app all clear focus so the keyboard never re-opens on return.
    val dismissComposer: () -> Unit = {
        try { focusManager.clearFocus() } catch (_: Throwable) {}
        try { keyboard?.hide() } catch (_: Throwable) {}
    }
    LaunchedEffect(ui.page) {
        if (ui.page != "chat") dismissComposer()
    }
    LaunchedEffect(ui.store.activeChatId, ui.incognito) {
        dismissComposer()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) dismissComposer()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    SideEffect {
        speech.onResult = { transcript ->
            val cur = latestDraft
            val sep = if (cur.isNotEmpty() && !cur.endsWith(" ") && !cur.endsWith("\n")) " " else ""
            val combined = cur + sep + transcript
            vm.setDraft(cur + sep + transcript)
            if (latestVoiceAutoSend && combined.isNotBlank() && !vm.ui.value.generating) {
                vm.sendMessage(combined)
            }
        }
        speech.onError = { msg -> vm.notify(msg, "warn") }
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            TaskSoundController.play(ctx, TaskSoundEvent.MIC_ON)
            speech.start(Tools.voiceLangFor(settings.lang))
        } else {
            vm.notify("Microphone permission needed for voice input", "warn")
        }
    }
    val hasMicPermission: () -> Boolean = {
        runCatching {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }
    val startSpeech: () -> Unit = voiceInput@{
        if (!latestVoiceInput) {
            vm.notify("Voice input is off. Turn it on in Settings → Voice.", "warn")
            return@voiceInput
        }
        try { keyboard?.hide() } catch (_: Throwable) {}
        try { focusManager.clearFocus() } catch (_: Throwable) {}
        if (!speech.isAvailable()) {
            vm.notify("Voice input is not available on this device.", "warn")
        } else if (hasMicPermission()) {
            TaskSoundController.play(ctx, TaskSoundEvent.MIC_ON)
            speech.start(Tools.voiceLangFor(settings.lang))
        } else {
            try {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } catch (_: Throwable) {
                vm.notify("Microphone permission needed for voice input", "warn")
            }
        }
    }

    // v3.2.0 — calling to AI was removed completely (no Call button, no active-call pill).

    // v3.0.0 — keep the "Select text" target valid after a message is deleted.
    LaunchedEffect(msgs.size) {
        if (selectIndex >= msgs.size) selectIndex = -1
    }

    // v3.0.0 — launcher shortcut "Voice input": starts the composer microphone once per request.
    LaunchedEffect(voiceTrigger) {
        if (voiceTrigger > 0) startSpeech()
    }

    // Back while the voice capsule is open cancels it; leaving Chat also cancels.
    BackHandler(enabled = speech.isListening) { speech.cancel() }
    LaunchedEffect(ui.page) {
        if (ui.page != "chat") {
            if (speech.isListening) speech.cancel()
            vm.setListening(false)
        }
    }
    // v2.8.1 — the header capsule shows "Listening…" and the header icon switches to the
    // listening icon (cupped hands + sound waves) for the whole time the voice capsule is
    // listening or converting speech to text (speech.isListening stays true through the Done →
    // result conversion). It clears immediately on Done / Cancel / Error / leaving Chat / dispose.
    LaunchedEffect(speech.isListening) {
        vm.setListening(speech.isListening)
    }
    DisposableEffect(speech) {
        onDispose { vm.setListening(false) }
    }

    val attachLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // v2.5.0 — reads the URI immediately and extracts real text (text, HTML, DOCX,
            // PPTX, XLSX, ODT, PDF) or routes a picked picture into the photo pipeline.
            try {
                vm.addFileFromUri(uri)
            } catch (_: Exception) {
                vm.notify("Could not read that file.", "error")
            }
        }
    }

    val codeSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val pc = pendingCode
        pendingCode = null
        if (uri != null && pc != null) {
            val ok = FileIo.writeText(ctx, uri, pc.first)
            // v2.4.7 — silent on success; only a failed save reports.
            if (!ok) vm.notify("Couldn't save the file.", "error")
        }
    }

    val onCopyCode: (String) -> Unit = { code ->
        clipboard.setText(AnnotatedString(code))
        TaskSoundController.play(ctx, TaskSoundEvent.COPY)
        // v2.4.7 — silent copy.
    }
    val onSaveCode: (String, String) -> Unit = { code, lang ->
        pendingCode = code to lang
        try {
            codeSaveLauncher.launch("solar-code.${Tools.labExt(Tools.normLang(lang))}")
        } catch (_: Exception) {
            vm.notify("Couldn't open the save dialog.", "error")
        }
    }

    val lastLen = msgs.lastOrNull()?.content?.length ?: 0
    LaunchedEffect(msgs.size, lastLen, ui.generating) {
        if (settings.autoScroll && msgs.isNotEmpty()) {
            try {
                // The blank streaming placeholder is rendered as the compact TypingRow pill
                // in place of its list item (v2.3.2), so the list item count always equals
                // msgs.size and the last item (index msgs.size - 1) is the one to follow.
                listState.scrollToItem((msgs.size - 1).coerceAtLeast(0))
            } catch (_: Exception) {}
        }
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    // v3.2.0 — reserve the 4-tab bar height (0.dp while the bar is hidden) so the composer and
    // the last message always sit above the bottom bar.
    val tabInset = LocalTabBarInset.current
    val bottomInset = if (imeBottomDp > 0.dp) imeBottomDp else navBottom

    Box(modifier = Modifier.fillMaxSize().background(Color(pal.bg)).pointerInput(Unit) {
        detectTapGestures(onTap = { dismissComposer() })
    }) {
        // Messages / empty state — full canvas, padded clear of the floating chrome and pill
        Box(modifier = Modifier.fillMaxSize()) {
            if (msgs.isEmpty()) {
                EmptyState(anonymous = ui.incognito)
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = statusTop + 96.dp,
                        bottom = bottomInset + tabInset + 116.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    val typingPending = ui.generating && msgs.lastOrNull()?.let { it.content.isNullOrBlank() && it.streaming && it.browserCard == null && it.weather == null } == true
                    itemsIndexed(msgs) { index, msg ->
                        // While waiting for the first real token (streaming && blank), the
                        // placeholder message renders as ONE compact TypingRow pill instead
                        // of an empty full-width card with a blinking cursor (v2.3.2).
                        if (typingPending && index == msgs.lastIndex) {
                            TypingRow()
                        } else {
                            val next = msgs.getOrNull(index + 1)
                            val gap = when {
                                next == null -> 0.dp
                                next.role == msg.role -> 6.dp
                                else -> 12.dp
                            }
                            val quoteIdx = ReplyLogic.findOriginalIndex(msgs, msg.replyToId, msg.replyToIndex)
                            val isHighlighted = highlight?.first == index
                            val flash by animateFloatAsState(
                                targetValue = if (isHighlighted) 1f else 0f,
                                animationSpec = tween(if (isHighlighted) 120 else 520),
                                label = "replyQuoteFlash"
                            )
                            val enters = index >= msgs.lastIndex - 1
                            Box(modifier = Modifier.padding(bottom = gap).then(if (enters) Modifier.bubbleEnter() else Modifier)) {
                                MessageItem(
                                    index = index,
                                    m = msg,
                                    vm = vm,
                                    ui = ui,
                                    voice = voice,
                                    onCopyCode = onCopyCode,
                                    onSaveCode = onSaveCode,
                                    onOpenImage = { url, alt ->
                                        TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                        imageView = url to alt
                                    },
                                    onToggleSelect = toggleSelectMessage,
                                    quoteTargetIndex = quoteIdx,
                                    onQuoteTap = { if (quoteIdx in msgs.indices) jumpToMessage(quoteIdx) },
                                    selectable = selectIndex == index
                                )
                                // v3.0.0 — brief gentle coral highlight flash over the original
                                // message after jumping to it from a quote chip (non-interactive).
                                if (isHighlighted && flash > 0.01f) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .background(Color(pal.accent).copy(alpha = 0.16f * flash), RoundedCornerShape(26.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Soft white mist behind the floating top chrome (=, center mark, ...),
        // drawn above the scrolling messages and below FloatingChatChrome's buttons.
        // A plain gradient Box has no pointer input, so taps pass through untouched.
        HeaderMistScrim(modifier = Modifier.align(Alignment.TopCenter))

        // Soft bottom fog / mist behind the floating composer capsule (v2.2.9),
        // mirrored from the header: above the scrolling messages and below the
        // composer pill, following the navigation bar and IME insets. No pointer
        // input, so taps still pass straight through to the message list.
        FooterMistScrim(modifier = Modifier.align(Alignment.BottomCenter))

        // Bottom stack: reply quote strip, scroll-to-bottom pill, edit bar, context chips,
        // attachment chips, active-call pill and the floating pill composer.
        val atBottom by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                last == null || (last.index >= info.totalItemsCount - 1 && last.offset + last.size <= info.viewportEndOffset + 24)
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = tabInset)
                .imePadding()
        ) {
            // v3.0.0 — clean Scroll-to-bottom pill while scrolled up in a long chat.
            // v3.3.0 — appears / vanishes with a spring scale + fade (AnimatedVisibility).
            AnimatedVisibility(
                visible = msgs.size > 3 && !atBottom,
                enter = fadeIn(SolarMotion.FadeTween) + scaleIn(initialScale = 0.7f, animationSpec = SolarMotion.SnappySpring) +
                    slideInVertically(SolarMotion.SlideTweenOffset) { it / 2 },
                exit = fadeOut(SolarMotion.FadeTween) + scaleOut(targetScale = 0.7f)
            ) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp), contentAlignment = Alignment.CenterEnd) {
                    Surface(
                        onClick = {
                            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                            swipeScope.launch {
                                try { listState.animateScrollToItem(msgs.lastIndex) } catch (_: Exception) {}
                            }
                        },
                        shape = CircleShape,
                        color = Color(pal.bgTertiary),
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                        modifier = Modifier.pressScale(0.90f)
                    ) {
                        Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                            SolarIcon(DarlexIcons.ChevronDown, "Scroll to bottom", Modifier.size(18.dp), tint = Color(pal.text))
                        }
                    }
                }
            }
            // v3.0.0 — swipe-to-reply composer quote strip (Replying to You / Solar + snippet + ×).
            // v3.3.0 — expands in / collapses out smoothly with AnimatedVisibility.
            val replyNow = ui.replyingTo
            var lastReplyTarget by remember { mutableStateOf<ReplyTarget?>(null) }
            if (replyNow != null) lastReplyTarget = replyNow
            AnimatedVisibility(
                visible = replyNow != null,
                enter = expandVertically(animationSpec = tween(SolarMotion.SLIDE_MS, easing = FastOutSlowInEasing)) + fadeIn(SolarMotion.FadeTween),
                exit = shrinkVertically(animationSpec = tween(SolarMotion.FADE_MS, easing = FastOutSlowInEasing)) + fadeOut(SolarMotion.FadeTween)
            ) {
                val reply = replyNow ?: lastReplyTarget
                if (reply != null) {
                    ReplyQuoteStrip(
                        reply = reply,
                        onCancel = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.cancelReply() }
                    )
                }
            }
            // Edit bar
            if (ui.editingIndex >= 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = Color(pal.accentSoft),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 6.dp)) {
                        SolarIcon(DarlexIcons.Pen, null, tint = Color(pal.accent), modifier = Modifier.size(15.dp))
                        Text(
                            "Editing a message — sending will replace it and everything after it.",
                            color = Color(pal.text),
                            fontSize = fsp(11.8f),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 7.dp)
                        )
                        TextButton(onClick = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.cancelEdit() }) { Text("Cancel", fontSize = fsp(12f)) }
                    }
                }
            }

            // Context chips — ultra-slim, only shown when text files are attached.
            // v2.3.4 — web search, calculator and RAG are always on automatically, so
            // they never appear here as toggle chips.
            // v2.4.8 — no enabled-status chip (Incognito / History off) is shown above the
            // composer; the spy icon and home-screen text indicate anonymous mode. With no
            // text attachments this row is skipped entirely, leaving zero empty gap.
            val textAttCount = ui.attachments.count { it.image == null }
            if (textAttCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ContextChip("clip", DarlexIcons.Paperclip, "$textAttCount ${if (textAttCount > 1) "files" else "file"} attached", true)
                }
            }

            // Attachment chips — photos as 56dp rounded thumbnails, text files as slim pills.
            // Sits right above the floating composer pill (v2.3.5).
            if (ui.attachments.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ui.attachments.forEachIndexed { idx, a ->
                        val img = a.image
                        if (img != null) {
                            Box {
                                PhotoThumb(
                                    path = ImageIo.fileFor(ctx, img.file).absolutePath,
                                    size = 56.dp,
                                    radius = 16.dp,
                                    desc = img.name,
                                    onClick = { imageView = ImageIo.fileFor(ctx, img.file).absolutePath to img.name }
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color(pal.bgElevated))
                                        .clickable { TaskSoundController.play(ctx, TaskSoundEvent.DELETE); vm.removeAttachment(idx) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    SolarIcon(DarlexIcons.Close, "Remove ${img.name}", tint = Color(pal.text), modifier = Modifier.size(10.dp))
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(pal.bgElevated),
                                shadowElevation = 0.dp,
                                tonalElevation = 0.dp
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp, end = 2.dp)) {
                                    SolarIcon(DarlexIcons.Paperclip, null, tint = Color(pal.textMuted), modifier = Modifier.size(13.dp))
                                    Text(a.name, color = Color(pal.text), fontSize = fsp(12f), maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp))
                                    Box(
                                        modifier = Modifier.size(26.dp).clip(CircleShape).clickable { TaskSoundController.play(ctx, TaskSoundEvent.DELETE); vm.removeAttachment(idx) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        SolarIcon(DarlexIcons.Close, "Remove ${a.name}", tint = Color(pal.textMuted), modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Single floating pill composer — soft flat gray capsule (v2.3.1).
            Box(modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp)) {
                Surface(
                    shape = RoundedCornerShape(32.dp),
                    color = Color(pal.bgTertiary),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (speech.isListening) {
                        // v2.3.3 — in-app voice capsule on the same flat gray surface:
                        // cancel ×, live waveform bars + live transcript, accent done ✓.
                        VoiceCapsule(
                            speech = speech,
                            onCancel = { speech.cancel() },
                            onDone = { speech.stopAndKeep() }
                        )
                    } else Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                    ) {
                        // Left: clean + button with compact sheet (photo / file / prompts)
                        // v3.3.0 — the + icon rotates 45° (to ×) with a snappy spring while the sheet is open.
                        val plusRotation by animateFloatAsState(
                            targetValue = if (plusOpen) 45f else 0f,
                            animationSpec = SolarMotion.SnappySpring,
                            label = "plusRotate"
                        )
                        ComposerIconButton(
                            icon = DarlexIcons.Add,
                            desc = "Attach a photo or file",
                            buttonSize = 44.dp,
                            iconSize = 24.dp,
                            tint = Color(pal.text),
                            iconRotation = plusRotation,
                            onClick = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); onOpenPlus() }
                        )

                        // Center: borderless multiline field (up to 6 lines)
                        BasicTextField(
                            value = ui.draft,
                            onValueChange = { vm.setDraft(it) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 2.dp, vertical = 10.dp),
                            textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(15.2f), lineHeight = fsp(21f)),
                            cursorBrush = SolidColor(Color(pal.accent)),
                            maxLines = 6,
                            keyboardOptions = KeyboardOptions(
                                imeAction = if (settings.enterToSend) ImeAction.Send else ImeAction.Default,
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            keyboardActions = KeyboardActions(onSend = { vm.sendMessage(); dismissComposer() }),
                            decorationBox = { inner ->
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (ui.draft.isEmpty()) {
                                        Text(
                                            "Message Solar...",
                                            color = Color(pal.textMuted).copy(alpha = 0.80f),
                                            fontSize = fsp(15.2f),
                                            lineHeight = fsp(21f),
                                            maxLines = 1
                                        )
                                    }
                                    inner()
                                }
                            }
                        )

                        // Right: mic (empty) -> circular accent send (typing) -> circular stop (streaming)
                        // v3.2.0 — no call button anywhere: the composer is + · field · mic/send/stop.
                        val hasContent = ui.draft.trim().isNotEmpty() || ui.attachments.isNotEmpty()
                        AnimatedContent(
                            targetState = when {
                                ui.generating -> 2
                                hasContent -> 1
                                else -> 0
                            },
                            transitionSpec = {
                                (fadeIn(tween(SolarMotion.FADE_MS)) + scaleIn(initialScale = 0.72f, animationSpec = SolarMotion.BouncySpring)) togetherWith
                                    (fadeOut(tween(SolarMotion.FADE_MS)) + scaleOut(targetScale = 0.72f))
                            },
                            label = "composerTrailing"
                        ) { mode ->
                            when (mode) {
                                2 -> CircleComposerButton(
                                    icon = DarlexIcons.Stop,
                                    desc = "Stop generating",
                                    bg = Color(pal.danger),
                                    tint = Color.White
                                ) { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.stopGeneration() }
                                1 -> CircleComposerButton(
                                    icon = DarlexIcons.ArrowUp,
                                    desc = "Send message",
                                    bg = Color(pal.accent),
                                    tint = Color(pal.onAccent)
                                ) { vm.sendMessage(); dismissComposer() }
                                else -> ComposerIconButton(
                                    icon = DarlexIcons.Microphone,
                                    desc = "Voice input",
                                    buttonSize = 44.dp,
                                    iconSize = 24.dp,
                                    tint = Color(pal.text),
                                    onClick = startSpeech
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    imageView?.let { (url, alt) -> ImageViewerDialog(url, alt) { imageView = null } }
}

@Composable
private fun ComposerIconButton(
    @DrawableRes icon: Int,
    desc: String,
    buttonSize: androidx.compose.ui.unit.Dp = 34.dp,
    iconSize: androidx.compose.ui.unit.Dp = 19.dp,
    tint: Color? = null,
    iconRotation: Float = 0f,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    Box(
        modifier = Modifier
            .size(buttonSize)
            .pressScale(0.88f)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(icon, desc, Modifier.size(iconSize).graphicsLayer { rotationZ = iconRotation }, tint = tint ?: Color(pal.textMuted))
    }
}

@Composable
private fun CircleComposerButton(
    @DrawableRes icon: Int,
    desc: String,
    bg: Color,
    tint: Color,
    onClick: () -> Unit
) {
    // v3.3.0 — spring scale/enable pop when the send (or stop) pill first appears.
    val reduceMotion = LocalReduceMotion.current
    val pop = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        if (reduceMotion) {
            pop.snapTo(1f)
            return@LaunchedEffect
        }
        try {
            pop.animateTo(1.14f, animationSpec = tween(90))
            pop.animateTo(1f, animationSpec = SolarMotion.BouncySpring)
        } catch (_: Throwable) {
            try { pop.snapTo(1f) } catch (_: Throwable) {}
        }
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .pressScale(0.90f)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(icon, desc, Modifier.size(20.dp), tint = tint)
    }
}

/**
 * Darlex 2.3.3 — flat in-app voice capsule shown inside the floating composer pill
 * while SpeechRecognizer is listening (same pal.bgTertiary surface, zero borders,
 * zero shadows). Left: circular flat Cancel ×. Center: 7 animated pill bars driven
 * by the live microphone level plus "Listening…" / the live partial transcript.
 * Right: circular accent Done ✓ that stops listening and keeps the text in the draft.
 */
@Composable
private fun VoiceCapsule(
    speech: SpeechInputController,
    onCancel: () -> Unit,
    onDone: () -> Unit
) {
    val pal = LocalPal.current
    val capsuleCtx = LocalContext.current
    val cancelInteraction = remember { MutableInteractionSource() }
    val doneInteraction = remember { MutableInteractionSource() }
    val level by animateFloatAsState(
        targetValue = speech.rmsLevel.coerceIn(0f, 1f),
        animationSpec = tween(90),
        label = "voiceLevel"
    )
    val transition = rememberInfiniteTransition(label = "voiceWave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(1300, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "voicePhase"
    )
    val partial = speech.partialText
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
    ) {
        // Left: circular flat Cancel ×
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color(pal.bgElevated))
                .clickable(interactionSource = cancelInteraction, indication = null) { TaskSoundController.play(capsuleCtx, TaskSoundEvent.MIC_OFF); onCancel() },
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(DarlexIcons.Close, "Cancel voice input", Modifier.size(19.dp), tint = Color(pal.text))
        }

        Spacer(Modifier.width(10.dp))

        // Center: live waveform bars + live transcript / Listening… label
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.height(24.dp)
            ) {
                for (i in 0 until 7) {
                    val wave = (cos((phase + i * 0.145f) * 2f * PI.toFloat()) + 1f) / 2f
                    val centerWeight = 1f - abs(i - 3) * 0.11f
                    val idle = 0.16f + 0.14f * wave
                    val active = (0.22f + 0.78f * level) * centerWeight * (0.55f + 0.45f * wave)
                    val frac = maxOf(idle, active).coerceIn(0.08f, 1f)
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height((5f + 19f * frac).dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(pal.accent).copy(alpha = 0.42f + 0.58f * frac))
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (partial.isBlank()) "Listening…" else partial,
                color = if (partial.isBlank()) Color(pal.textMuted) else Color(pal.text),
                fontSize = fsp(if (partial.isBlank()) 13.5f else 14.5f),
                lineHeight = fsp(19f),
                fontWeight = if (partial.isBlank()) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.width(10.dp))

        // Right: accent Done ✓ — keeps the recognized text in the composer
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color(pal.accent))
                .clickable(interactionSource = doneInteraction, indication = null) { TaskSoundController.play(capsuleCtx, TaskSoundEvent.MIC_OFF); onDone() },
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(DarlexIcons.Check, "Keep voice text", Modifier.size(20.dp), tint = Color(pal.onAccent))
        }
    }
}

// v2.3.5 — safely downsampled local photo thumbnail (16–18dp rounded corners, zero border/shadow).
@Composable
private fun PhotoThumb(
    path: String,
    size: androidx.compose.ui.unit.Dp,
    radius: androidx.compose.ui.unit.Dp,
    desc: String = "Photo",
    onClick: (() -> Unit)? = null
) {
    val pal = LocalPal.current
    var bmp by remember(path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) {
        val loaded = withContext(Dispatchers.IO) { ImageIo.loadBitmap(File(path), 512) }
        bmp = loaded
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(Color(pal.bgTertiary))
            .then(if (onClick != null) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        val image = bmp
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = desc,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            SolarIcon(DarlexIcons.Gallery, null, Modifier.size(size / 3), tint = Color(pal.textMuted).copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun ContextChip(label: String, @DrawableRes icon: Int, text: String, active: Boolean, onClick: (() -> Unit)? = null) {
    val pal = LocalPal.current
    val shape = RoundedCornerShape(50)
    var modifier = Modifier
        .background(if (active) Color(pal.accentSoft) else Color(pal.bgElevated), shape)
    if (onClick != null) modifier = modifier.clickable { onClick() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        SolarIcon(icon, null, Modifier.size(12.5.dp), tint = if (active) Color(pal.accent) else Color(pal.textMuted))
        Spacer(Modifier.width(4.dp))
        Text(
            text,
            color = if (active) Color(pal.accent) else Color(pal.textMuted),
            fontSize = fsp(11.8f),
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun EmptyState(anonymous: Boolean = false) {
    val pal = LocalPal.current
    val reduceMotion = LocalReduceMotion.current
    // v3.3.2 — the home greeting rotates through a curated pool (time-aware greetings, friendly
    // check-ins and warm open prompts). A fresh line is picked every time a new empty chat
    // opens (or on cold launch); the fixed hour greeting from 3.3.1 is passed as `previous` so
    // the first line is never the same static text the user just left behind.
    val hourOfDay = { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val previous = remember { Tools.greetingForHour(hourOfDay()) }
    var greeting by remember(anonymous) {
        mutableStateOf(HomeGreetings.pickGreeting(hourOfDay(), previous, anonymous))
    }
    // Calm auto-rotation every ~18 s while the empty screen sits idle; frozen under reduced motion.
    LaunchedEffect(greeting, anonymous) {
        if (reduceMotion) return@LaunchedEffect
        delay(HomeGreetings.AUTO_ROTATE_MS)
        greeting = HomeGreetings.pickGreeting(hourOfDay(), greeting, anonymous)
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // v3.1.0 — the real Solar character greets you on the empty chat screen:
            // the cozy acorn pose normally, and the back view during anonymous mode.
            // v3.3.3 — in-page character poses stay completely still (the only animated
            // character is the home-page top header mark); no float modifier on this pose.
            SolarPoseImage(
                pose = if (anonymous) SolarPose.BACK else SolarPose.ACORN,
                size = 132.dp,
                contentDescription = if (anonymous) "Solar from behind in anonymous mode" else "Solar holding an acorn"
            )
            Spacer(Modifier.height(10.dp))
            // v2.3.7 — the empty home screen is just the clean centered greeting ("Good day");
            // the animated app mark now lives only in the top header above the "Solar" capsule.
            // v3.3.2 — cross-fade + subtle vertical slide between greetings; tap to cycle.
            AnimatedContent(
                targetState = greeting,
                transitionSpec = {
                    if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                    else (fadeIn(SolarMotion.FadeTween) + slideInVertically(SolarMotion.SlideTweenOffset) { it / 6 }) togetherWith
                        (fadeOut(SolarMotion.FadeTween) + slideOutVertically(SolarMotion.SlideTweenOffset) { -it / 6 })
                },
                label = "homeGreeting"
            ) { line ->
                Text(
                    line,
                    color = Color(pal.text),
                    fontSize = fsp(25f),
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .pressScale(0.96f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            greeting = HomeGreetings.pickGreeting(hourOfDay(), line, anonymous)
                        }
                )
            }
            // v2.4.6 — anonymous (spy) chat mode: directly below the greeting, flat borderless
            // typography (zero card box, zero border, zero icon) stating the mode is active.
            if (anonymous) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Anonymous chat mode is active",
                    color = Color(pal.textMuted),
                    fontSize = fsp(13.5f),
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "Messages won't be saved to history",
                    color = Color(pal.textMuted).copy(alpha = 0.72f),
                    fontSize = fsp(12f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun TypingRow() {
    val pal = LocalPal.current
    // One shared phase drives a calm staggered wave across the three dots (v2.3.2).
    val transition = rememberInfiniteTransition(label = "typingPill")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(1150), repeatMode = RepeatMode.Restart),
        label = "typingPhase"
    )
    val lightDim = Color(0xFFA6A6A6)
    val lightPeak = Color(0xFFC8C8C8)
    // Single compact left-aligned pill — pure white surface, zero border, zero shadow.
    Surface(
        shape = RoundedCornerShape(50),
        color = Color(pal.bgElevated),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = Modifier.wrapContentWidth(Alignment.Start)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.5.dp),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            for (i in 0 until 3) {
                val wave = (cos((phase + i * 0.17f) * (2f * PI.toFloat())) + 1f) / 2f
                val dotColor = if (pal.isLight) {
                    lerp(lightDim, lightPeak, wave)
                } else {
                    Color(pal.textMuted).copy(alpha = 0.28f + 0.42f * wave)
                }
                Box(
                    modifier = Modifier
                        .size(9.5.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
    }
}

/** Subtle blinking caret shown while a reply is streaming. */
@Composable
private fun BlinkingCursor(color: Color, fontSize: Float = 14f, topPad: Int = 1) {
    val transition = rememberInfiniteTransition(label = "cursor")
    val alpha by transition.animateFloat(
        initialValue = 0.12f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(520), repeatMode = RepeatMode.Reverse),
        label = "cursorAlpha"
    )
    Text(
        "▍",
        color = color.copy(alpha = alpha),
        fontSize = fsp(fontSize),
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = topPad.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageItem(
    index: Int,
    m: DarlexMessage,
    vm: DarlexViewModel,
    ui: DarlexUiState,
    voice: VoiceController,
    onCopyCode: (String) -> Unit,
    onSaveCode: (String, String) -> Unit,
    onOpenImage: (String, String) -> Unit,
    onToggleSelect: (Int) -> Unit,
    quoteTargetIndex: Int = -1,
    onQuoteTap: () -> Unit = {},
    selectable: Boolean = false
) {
    val pal = LocalPal.current
    val settings = ui.store.settings
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swipeScope = rememberCoroutineScope()
    val isUser = m.role == "user"
    var userExpanded by remember { mutableStateOf(false) }
    // v3.1.0 — hoisted Sources bottom sheet for this answer (opened by its Sources pill card).
    var sourcesSheet by remember { mutableStateOf(false) }
    // v2.3.3 — zero-ripple interaction for message cards (no gray highlight box on tap).
    val pressInteraction = remember { MutableInteractionSource() }
    val customAccent = if (settings.accentCustom && Theme.isValidHex(settings.accent)) Theme.parseColor(settings.accent) else null
    val targetKey = when {
        ui.incognito -> "incognito"
        !settings.saveHistory -> "ephemeral"
        else -> "chat:${ui.store.activeChatId ?: ""}"
    }
    val speakKey = "$targetKey:$index"
    val speaking = ui.speakingKey == speakKey

    // v3.0.0 — swipe-to-reply: horizontal drag with smooth spring-back resistance. The swipe
    // only starts after a real horizontal drag (vertical LazyColumn scrolling and the long-press
    // actions modal keep working untouched); a haptic tick fires once the 64 dp threshold is
    // crossed and releasing starts a reply to this message.
    val swipeOffset = remember(index, m.mid) { Animatable(0f) }
    val swipeEnabled = !m.streaming
    var ticked by remember(index, m.mid) { mutableStateOf(false) }
    val swipeModifier = Modifier.pointerInput(index, m.mid, swipeEnabled) {
        if (!swipeEnabled) return@pointerInput
        val d = density.density
        detectHorizontalDragGestures(
            onDragStart = { ticked = false },
            onHorizontalDrag = { change, dragAmount ->
                if (dragAmount == 0f) return@detectHorizontalDragGestures
                change.consume()
                val rawPx = (swipeOffset.value + dragAmount).coerceAtLeast(0f)
                val nextDp = ReplyLogic.resistedOffsetDp(rawPx / d, ReplyLogic.MAX_SWIPE_DP, ReplyLogic.SWIPE_THRESHOLD_DP)
                val nextPx = nextDp * d
                swipeScope.launch { try { swipeOffset.snapTo(nextPx) } catch (_: Exception) {} }
                val reached = ReplyLogic.reachesThreshold(nextDp)
                if (reached && !ticked) {
                    ticked = true
                    try { haptic.performHapticFeedback(HapticFeedbackType.LongPress) } catch (_: Throwable) {}
                } else if (!reached) {
                    ticked = false
                }
            },
            onDragEnd = {
                val reached = ReplyLogic.reachesThreshold(swipeOffset.value / d)
                swipeScope.launch {
                    try {
                        swipeOffset.animateTo(
                            0f,
                            spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy)
                        )
                    } catch (_: Exception) {
                        try { swipeOffset.snapTo(0f) } catch (_: Exception) {}
                    }
                }
                if (reached) {
                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                    vm.startReply(index)
                }
            },
            onDragCancel = {
                swipeScope.launch {
                    try {
                        swipeOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                    } catch (_: Exception) {
                        try { swipeOffset.snapTo(0f) } catch (_: Exception) {}
                    }
                }
            }
        )
    }
    val swipeProgress = ReplyLogic.arrowProgress(swipeOffset.value / density.density)
    val swipeReady = ReplyLogic.reachesThreshold(swipeOffset.value / density.density)

    val onCopy: () -> Unit = {
        val copyText = if (isUser) (m.shown?.takeIf { it.isNotBlank() } ?: m.content) else m.content
        clipboard.setText(AnnotatedString(copyText))
        TaskSoundController.play(ctx, TaskSoundEvent.COPY)
        // v2.4.7 — silent copy.
    }
    val onSpeak: () -> Unit = {
        if (speaking) {
            voice.stop()
            vm.setSpeakingKey(null)
        } else if (!voice.isReady) {
            vm.notify("Speech is not available on this device.", "warn")
        } else {
            voice.onFinish = { vm.setSpeakingKey(null) }
            val ok = voice.speak(
                Tools.stripForSpeech(m.content),
                settings.voiceRate, settings.voicePitch, settings.voiceVolume, speakKey
            )
            if (ok) vm.setSpeakingKey(speakKey) else vm.notify("Speech is not available on this device.", "warn")
        }
    }

    if (isUser) {
        val hasImages = m.images.isNotEmpty()
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Box(modifier = Modifier.padding(start = 44.dp)) {
                // Emerging reply-arrow glyph revealed behind the bubble while swiping right.
                SwipeReplyGlyph(progress = swipeProgress, ready = swipeReady)
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(BubbleColors.userBubble(pal, customAccent)),
                    modifier = Modifier
                        .graphicsLayer { translationX = swipeOffset.value }
                        .then(swipeModifier)
                        .combinedClickable(
                            interactionSource = pressInteraction,
                            indication = null,
                            onClickLabel = "Show quick actions",
                            onLongClickLabel = if (selectable) "Done selecting" else "Select text",
                            onClick = {
                                TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                userExpanded = !userExpanded
                            },
                            onLongClick = { onToggleSelect(index) }
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(
                            horizontal = if (hasImages) 8.dp else 18.dp,
                            vertical = if (hasImages) 8.dp else 11.dp
                        )
                    ) {
                        val bubbleText = m.shown ?: m.content
                        // v3.0.0 — quoted reply chip above the user's own words; tapping it
                        // smoothly scrolls to the original message with a brief highlight flash.
                        if (m.hasReplyQuote) {
                            QuoteChip(
                                role = m.replyToRole,
                                snippet = m.replyToSnippet,
                                container = Color(pal.bgElevated).copy(alpha = 0.62f),
                                enabled = quoteTargetIndex >= 0,
                                onClick = onQuoteTap
                            )
                            if (hasImages || bubbleText.isNotBlank()) Spacer(Modifier.height(6.dp))
                        }
                        if (hasImages) {
                            // v2.3.5 — actual rounded photo preview(s) inside the #B9E0FD bubble.
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                m.images.forEach { img ->
                                    val side = if (m.images.size == 1) 188.dp else 126.dp
                                    val path = ImageIo.fileFor(ctx, img.file).absolutePath
                                    PhotoThumb(
                                        path = path,
                                        size = side,
                                        radius = 18.dp,
                                        desc = img.name,
                                        onClick = { onOpenImage(path, img.name) }
                                    )
                                }
                            }
                        }
                        if (bubbleText.isNotBlank()) {
                            val textModifier = Modifier.padding(
                                start = if (hasImages) 10.dp else 0.dp,
                                end = if (hasImages) 10.dp else 0.dp,
                                top = if (hasImages) 6.dp else 0.dp,
                                bottom = if (hasImages) 3.dp else 0.dp
                            )
                            if (selectable) {
                                SelectionContainer(modifier = textModifier) {
                                    Text(
                                        bubbleText,
                                        color = Color(BubbleColors.userText(pal)),
                                        fontSize = fsp(15f),
                                        lineHeight = fsp(22f)
                                    )
                                }
                            } else {
                                Text(
                                    bubbleText,
                                    color = Color(BubbleColors.userText(pal)),
                                    fontSize = fsp(15f),
                                    lineHeight = fsp(22f),
                                    modifier = textModifier
                                )
                            }
                        }
                    }
                }
            }
            // v3.2.0 — long-press toggles opt-in text selection for this message (no sheet).
            if (userExpanded) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    if (settings.timestamps && m.ts > 0) {
                        Text(Tools.formatTime(m.ts), color = Color(pal.textMuted), fontSize = fsp(10.5f), modifier = Modifier.padding(end = 4.dp))
                    }
                    MsgIcon(DarlexIcons.Pen, "Edit message") { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.editMessage(index) }
                    MsgIcon(DarlexIcons.Copy, "Copy message") { onCopy() }
                    MsgIcon(DarlexIcons.Trash, "Delete message") { TaskSoundController.play(ctx, TaskSoundEvent.DELETE); vm.deleteMessage(index) }
                }
            }
        }
        return
    }

    // AI message — clean borderless card, uniform 24dp corners, no avatar/name chrome
    Box(modifier = Modifier.fillMaxWidth()) {
        // Emerging reply-arrow glyph behind the card while swiping right.
        SwipeReplyGlyph(progress = swipeProgress, ready = swipeReady)
        Column(modifier = Modifier.fillMaxWidth().graphicsLayer { translationX = swipeOffset.value }) {
            if (m.pinned) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(Color(pal.accentSoft), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    SolarIcon(DarlexIcons.Pin, null, Modifier.size(11.dp), tint = Color(pal.accent))
                    Spacer(Modifier.width(3.dp))
                    Text("Pinned", color = Color(pal.accent), fontSize = fsp(10.5f), fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(6.dp))
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(BubbleColors.assistantBubble(pal, m.error)),
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(swipeModifier)
                    .combinedClickable(
                        interactionSource = pressInteraction,
                        indication = null,
                        onClickLabel = "Reply",
                        onLongClickLabel = if (selectable) "Done selecting" else "Select text",
                        onClick = { TaskSoundController.play(ctx, TaskSoundEvent.TAP) },
                        onLongClick = { onToggleSelect(index) }
                    )
            ) {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                    // v3.0.0 — quoted reply chip at the top of the reply bubble.
                    if (m.hasReplyQuote) {
                        QuoteChip(
                            role = m.replyToRole,
                            snippet = m.replyToSnippet,
                            container = Color(pal.bgTertiary),
                            enabled = quoteTargetIndex >= 0,
                            onClick = onQuoteTap
                        )
                        if (!(m.streaming && m.content.isEmpty())) Spacer(Modifier.height(10.dp))
                    }
                    val weatherReport = m.weather
                    if (m.streaming && m.content.isEmpty() && weatherReport == null) {
                        BlinkingCursor(color = Color(pal.accent), fontSize = 15f, topPad = 0)
                    } else {
                        // v3.4.3 — the live interactive Weather Card sits at the top of the reply
                        // card, right above Solar's concise natural text answer.
                        if (weatherReport != null) {
                            WeatherCardView(
                                report = weatherReport,
                                unit = WeatherEngine.TempUnit.fromKey(ui.store.settings.weatherUnit),
                                onUnitChange = { newUnit -> vm.setWeatherUnit(newUnit) }
                            )
                        }
                        if (m.streaming && m.content.isEmpty()) {
                            BlinkingCursor(color = Color(pal.accent), fontSize = 14f, topPad = 0)
                        } else {
                        // v2.10.2 — permission-only browser control: the task card inside the reply
                        // bubble owns everything the user sees (live step status, compact Stop,
                        // inline permission request). There is no browser to open.
                        if (m.browserCard != null) {
                            val liveBrowser = ui.browser?.takeIf { it.messageTarget == targetKey && it.messageIndex == index }
                            BrowserActionCard(
                                card = m.browserCard,
                                live = liveBrowser,
                                onStop = {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    vm.stopBrowserTask()
                                },
                                onAllow = {
                                    TaskSoundController.play(ctx, TaskSoundEvent.BROWSER)
                                    vm.allowBrowserPermission()
                                },
                                onDeny = {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    vm.denyBrowserPermission()
                                },
                                onOpenSite = { url ->
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    // v3.1.0 — a tapped result link opens inside Solar's Internal
                                    // In-App Browser (not an external browser app).
                                    if (BrowserUrlGuard.isAllowed(url)) vm.openInAppBrowser(url)
                                }
                            )
                            if (m.content.isNotBlank()) Spacer(Modifier.height(10.dp))
                        }
                        // v2.6.0 — a real AI-generated image: square raster card in the bubble,
                        // short caption and a Save JPG pill; tap opens the compact floating preview card.
                        // Legacy v2.5.5 SVG messages still render with the vector preview.
                        if (!m.generatedImagePath.isNullOrBlank()) {
                            GeneratedImageBlock(
                                path = m.generatedImagePath!!,
                                caption = m.content,
                                onError = { msg -> vm.notify(msg, "error") }
                            )
                        } else if (!m.generatedSvg.isNullOrBlank()) {
                            SvgGeneratedBlock(
                                svg = m.generatedSvg!!,
                                caption = m.content,
                                onError = { msg -> vm.notify(msg, "error") }
                            )
                        } else {
                            SolarUriHandlerProvider(vm) {
                                MarkdownText(
                                    text = m.content,
                                    pal = pal,
                                    settings = settings,
                                    onCopyCode = onCopyCode,
                                    onSaveCode = onSaveCode,
                                    onOpenImage = onOpenImage,
                                    selectable = selectable
                                )
                            }
                        }
                        if (m.streaming) {
                            BlinkingCursor(color = Color(pal.accent), fontSize = 14f, topPad = 2)
                        }
                        }
                    }
                    if (!m.streaming && m.content.isBlank() && m.generatedSvg.isNullOrBlank() && m.generatedImagePath.isNullOrBlank() && m.browserCard == null && m.weather == null) {
                        Text("(empty reply)", color = Color(pal.textMuted), fontSize = fsp(13.5f))
                    }
                }
            }
            // v3.1.0 — compact Sources card right below the AI answer card when it has sources.
            // Tapping it opens the Sources bottom sheet; tapping a row opens the page inside
            // Solar's Internal In-App Browser. v3.3.0 — smooth AnimatedVisibility entrance.
            val showSources = !m.streaming && m.sources.isNotEmpty()
            AnimatedVisibility(
                visible = showSources,
                enter = fadeIn(SolarMotion.FadeTween) +
                    expandVertically(animationSpec = tween(SolarMotion.SLIDE_MS, easing = FastOutSlowInEasing)) +
                    slideInVertically(animationSpec = tween(SolarMotion.SLIDE_MS, easing = FastOutSlowInEasing)) { it / 3 },
                exit = fadeOut(SolarMotion.FadeTween) +
                    shrinkVertically(animationSpec = tween(SolarMotion.FADE_MS, easing = FastOutSlowInEasing))
            ) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    SourcesPillCard(
                        sources = m.sources,
                        onClick = {
                            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                            sourcesSheet = true
                        }
                    )
                }
            }
            // v3.2.0 — clean, subtle inline icons under every finished AI reply: Copy,
            // Read aloud / Stop, Regenerate. No extra actions button and no modal sheet.
            AnimatedVisibility(
                visible = !m.streaming && m.content.isNotBlank(),
                enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(160))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 3.dp)) {
                    MsgIcon(DarlexIcons.Copy, "Copy response") { onCopy() }
                    MsgIcon(DarlexIcons.VolumeLoud, if (speaking) "Stop reading" else "Read aloud", speaking) { TaskSoundController.play(ctx, TaskSoundEvent.TAP); onSpeak() }
                    MsgIcon(DarlexIcons.Refresh, "Regenerate response") { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.regenerate(index) }
                    if (settings.timestamps && m.ts > 0) {
                        Text(Tools.formatTime(m.ts), color = Color(pal.textMuted), fontSize = fsp(10.5f), modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
        if (sourcesSheet) {
            SourcesSheet(
                sources = m.sources,
                onDismiss = { sourcesSheet = false },
                onOpen = { url ->
                    sourcesSheet = false
                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                    vm.openInAppBrowser(url)
                }
            )
        }
    }
}

/**
 * Solar 3.1.0 — compact flat rounded Sources pill shown right below an AI answer card.
 * v3.2.1 — up to 3 overlapping circular real source favicons (with a clean 1.5 dp ring
 * separating each circle) + "Sources · N" + chevron. 14 dp radius, subtle Light/Dark tint.
 */
@Composable
private fun SourcesPillCard(sources: List<MessageSource>, onClick: () -> Unit) {
    val pal = LocalPal.current
    val interaction = remember { MutableInteractionSource() }
    val ring = if (pal.isLight) Color(0xFFECECEF) else Color(pal.bgTertiary)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .wrapContentWidth(Alignment.Start)
            .pressScale(0.95f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pal.isLight) Color(0xFFECECEF) else Color(pal.bgTertiary))
            .clickable(interactionSource = interaction, indication = null, onClickLabel = "Show sources", onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        // Overlapping circular source favicons (up to 3) with a 1.5 dp separating ring.
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp), verticalAlignment = Alignment.CenterVertically) {
            for (s in sources.take(3)) {
                val host = s.domain.ifBlank { SourcesExtractor.domainOf(s.url) }
                SourceFaviconBadge(
                    domain = host,
                    size = 18.dp,
                    ringColor = ring,
                    ringWidth = 1.5.dp
                )
            }
        }
        Spacer(Modifier.width(7.dp))
        SolarIcon(DarlexIcons.Globe, null, Modifier.size(13.dp), tint = Color(pal.accent))
        Spacer(Modifier.width(5.dp))
        Text(
            "Sources · ${sources.size}",
            color = Color(pal.text),
            fontSize = fsp(12f),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(Modifier.width(4.dp))
        SolarIcon(
            DarlexIcons.ChevronDown,
            null,
            Modifier.size(14.dp).graphicsLayer { rotationZ = -90f },
            tint = Color(pal.textMuted)
        )
    }
}

/**
 * Solar 3.1.0 — the Sources bottom sheet: every source as a clean row (title, domain pill,
 * optional 1-line snippet, open arrow). Tapping a row opens it in the Internal In-App Browser.
 */
@Composable
private fun SourcesSheet(sources: List<MessageSource>, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val pal = LocalPal.current
    FlatModalSheet(onDismissRequest = onDismiss, title = "Sources", subtitle = "${sources.size} source${if (sources.size == 1) "" else "s"}") {
        for (s in sources) {
            val interaction = remember(s.url) { MutableInteractionSource() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(interactionSource = interaction, indication = null, onClick = { onOpen(s.url) })
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                // v3.2.1 — crisp 28×28 dp rounded real source favicon at the leading edge.
                val host = s.domain.ifBlank { SourcesExtractor.domainOf(s.url) }
                SourceFaviconBadge(
                    domain = host,
                    size = 28.dp,
                    shape = RoundedCornerShape(8.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        s.title,
                        color = Color(pal.text),
                        fontSize = fsp(13.2f),
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = fsp(17.5f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(pal.bgTertiary))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            s.domain,
                            color = Color(pal.textMuted),
                            fontSize = fsp(10.2f),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                    if (s.snippet.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            s.snippet,
                            color = Color(pal.textMuted),
                            fontSize = fsp(11.2f),
                            lineHeight = fsp(15f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                SolarIcon(
                    DarlexIcons.ArrowUp,
                    "Open source",
                    Modifier.size(15.dp).graphicsLayer { rotationZ = 90f },
                    tint = Color(pal.textMuted)
                )
            }
        }
    }
}

/**
 * Solar 3.0.0 — the Solar reply arrow that emerges behind a message card while swiping right.
 * It sits at the leading edge, fades/scales in with the drag progress and turns coral once the
 * 64 dp reply threshold is reached.
 */
@Composable
private fun BoxScope.SwipeReplyGlyph(progress: Float, ready: Boolean) {
    val pal = LocalPal.current
    if (progress <= 0.01f) return
    val p = progress.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .align(Alignment.CenterStart)
            .padding(start = 4.dp)
            .size(30.dp)
            .graphicsLayer {
                alpha = p
                val s = 0.55f + 0.45f * p
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(if (ready) Color(pal.accentSoft) else Color(pal.bgTertiary)),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(
            DarlexIcons.Reply,
            "Reply to message",
            Modifier.size(17.dp),
            tint = if (ready) Color(pal.accent) else Color(pal.textMuted)
        )
    }
}

/**
 * Solar 3.0.0 — subtle quote chip shown inside a message that replies to another message:
 * reply arrow + role name (You / Solar) + 1–2 line snippet. Tapping it scrolls to the original.
 */
@Composable
private fun QuoteChip(
    role: String,
    snippet: String,
    container: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(container)
            .then(
                if (enabled) Modifier.clickable(interactionSource = interaction, indication = null, onClickLabel = "Jump to quoted message", onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        SolarIcon(DarlexIcons.Reply, null, Modifier.size(12.dp), tint = Color(pal.accent))
        Spacer(Modifier.width(5.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                ReplyLogic.roleLabel(role),
                color = Color(pal.accent),
                fontSize = fsp(10.2f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                snippet,
                color = Color(pal.textMuted),
                fontSize = fsp(11.4f),
                lineHeight = fsp(15f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Solar 3.0.0 — composer quote strip shown right above the composer pill while replying:
 * "Replying to You" / "Replying to Solar", a crisp 1–2 line snippet preview and a × cancel.
 */
@Composable
private fun ReplyQuoteStrip(
    reply: ReplyTarget,
    onCancel: () -> Unit
) {
    val pal = LocalPal.current
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 2.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(pal.bgElevated),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
        ) {
            SolarIcon(DarlexIcons.Reply, null, Modifier.size(14.dp), tint = Color(pal.accent))
            Spacer(Modifier.width(7.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    reply.header,
                    color = Color(pal.accent),
                    fontSize = fsp(11.2f),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    reply.snippet.ifBlank { "(no text)" },
                    color = Color(pal.textMuted),
                    fontSize = fsp(12f),
                    lineHeight = fsp(15.5f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(interactionSource = interaction, indication = null, onClickLabel = "Cancel reply", onClick = onCancel),
                contentAlignment = Alignment.Center
            ) {
                SolarIcon(DarlexIcons.Close, "Cancel reply", Modifier.size(15.dp), tint = Color(pal.textMuted))
            }
        }
    }
}

/**
 * v2.10.2 — permission-only Browser action card shown inside the assistant reply bubble:
 * task badge + target site, live step status, a compact Stop pill while Solar works and the
 * inline Permission request card (Allow / Deny for confirmable steps; Deny / Open site in
 * external browser for sign-in, human check, code or card steps). There is no browser-open
 * trigger — the user can never open or browse inside Solar's hidden WebView.
 */
@Composable
private fun BrowserActionCard(
    card: BrowserCard,
    live: BrowserAgentUi?,
    onStop: () -> Unit,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
    onOpenSite: (String) -> Unit
) {
    val pal = LocalPal.current
    val status = live?.status ?: card.status
    val done = live?.done ?: card.done
    val running = live?.running == true
    val permission = live?.permission
    val statusColor = Color(browserStatusColorInt(pal, status))
    val statusBg = when {
        done -> Color(pal.success).copy(alpha = 0.14f)
        status == BrowserAgentStatus.WAITING -> Color(pal.accentSoft)
        status == BrowserAgentStatus.READY || status == BrowserAgentStatus.STOPPED -> Color(pal.bg)
        else -> Color(pal.accentSoft)
    }
    val kindIcon = when (card.kind) {
        BrowserTaskKind.SOCIAL_LATEST_POST -> DarlexIcons.ChatBubble
        BrowserTaskKind.SITE_ACTION -> DarlexIcons.Hand
        else -> DarlexIcons.Globe
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(pal.bgTertiary))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            SolarIconBadge(kindIcon, size = 32.dp, iconSize = 16.dp, radius = 10.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    card.badge + " · " + card.site,
                    color = Color(pal.text),
                    fontSize = fsp(13.5f),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    card.query.ifBlank { displayUrl(card.url) },
                    color = Color(pal.textMuted),
                    fontSize = fsp(11.2f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                status,
                color = statusColor,
                fontSize = fsp(10.6f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(statusBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        // Live step status + compact Stop pill while Solar works in the background.
        val stepLine = live?.stepText?.takeIf { it.isNotBlank() }
        if (live != null && (running || (live.waiting && permission == null))) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (stepLine != null) {
                    Text(
                        stepLine,
                        color = Color(pal.text),
                        fontSize = fsp(11.8f),
                        lineHeight = fsp(15.5f),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.width(8.dp))
                BrowserCardPill(label = "Stop", icon = DarlexIcons.Stop, danger = true, onClick = onStop)
            }
        }
        if (permission != null) {
            Spacer(Modifier.height(10.dp))
            val permIcon = when (permission.kind) {
                PermissionKind.LOGIN_CREDENTIALS -> DarlexIcons.LockPassword
                PermissionKind.CAPTCHA_CHECK -> DarlexIcons.ShieldCheck
                PermissionKind.PAYMENT_OR_CHECKOUT -> DarlexIcons.Wallet
                PermissionKind.OTP_CODE -> DarlexIcons.LockPassword
                else -> DarlexIcons.ShieldLock
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(pal.accentSoft))
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SolarIcon(permIcon, null, modifier = Modifier.size(15.dp), tint = Color(pal.accent))
                    Spacer(Modifier.width(6.dp))
                    Text("Permission request", color = Color(pal.textMuted), fontSize = fsp(10.4f), fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(3.dp))
                Text(permission.label, color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(permission.reason, color = Color(pal.text), fontSize = fsp(11.8f), lineHeight = fsp(15.5f))
                Spacer(Modifier.height(3.dp))
                Text(
                    PermissionKind.cardExplanation(permission.kind),
                    color = Color(pal.textMuted),
                    fontSize = fsp(11f),
                    lineHeight = fsp(14.5f)
                )
                Spacer(Modifier.height(10.dp))
                // FlowRow so "Deny" + "Open site in external browser" wrap cleanly on narrow screens.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (permission.confirmable) {
                        BrowserCardPill(label = "Allow", icon = DarlexIcons.Check, primary = true, onClick = onAllow)
                        BrowserCardPill(label = "Deny", icon = DarlexIcons.Close, danger = true, onClick = onDeny)
                    } else {
                        BrowserCardPill(label = "Deny", icon = DarlexIcons.Close, danger = true, onClick = onDeny)
                        BrowserCardPill(
                            label = "Open site in external browser",
                            icon = DarlexIcons.Globe,
                            primary = false,
                            onClick = { onOpenSite(live?.currentUrl?.takeIf { it.isNotBlank() } ?: card.url) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            displayUrl(live?.currentUrl?.takeIf { it.isNotBlank() } ?: card.url),
            color = Color(pal.textMuted),
            fontSize = fsp(10.8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BrowserCardPill(
    label: String,
    @DrawableRes icon: Int,
    primary: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val interaction = remember { MutableInteractionSource() }
    val bg = when {
        primary -> Color(pal.accent)
        danger -> Color(pal.danger).copy(alpha = 0.14f)
        else -> Color(pal.bgElevated)
    }
    val fg = when {
        primary -> Color(pal.onAccent)
        danger -> Color(pal.danger)
        else -> Color(pal.text)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp)
    ) {
        SolarIcon(icon, null, modifier = Modifier.size(14.dp), tint = fg)
        Spacer(Modifier.width(5.dp))
        Text(label, color = fg, fontSize = fsp(11.6f), fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun MsgIcon(@DrawableRes icon: Int, desc: String, active: Boolean = false, onClick: () -> Unit) {
    val pal = LocalPal.current
    Box(
        modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(
            icon,
            contentDescription = desc,
            tint = if (active) Color(pal.accent) else Color(pal.textMuted).copy(alpha = 0.85f),
            modifier = Modifier.size(15.5.dp)
        )
    }
}

@Composable
fun ImageViewerDialog(url: String, alt: String, onDismiss: () -> Unit) {
    val pal = LocalPal.current
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    var error by remember(url) { mutableStateOf(false) }
    val isRemote = url.startsWith("http://") || url.startsWith("https://")
    LaunchedEffect(url) {
        if (!isRemote) {
            // v2.3.5 — local attached photo (filesDir/attachments).
            val bmp = withContext(Dispatchers.IO) { ImageIo.loadBitmap(File(url), 2048) }
            bitmap = bmp
            if (bmp == null) error = true
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder().url(url).header("User-Agent", "Solar-Android/2.4").build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body
                    if (resp.isSuccessful && body != null) {
                        val bytes = body.bytes()
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        withContext(Dispatchers.Main) {
                            bitmap = bmp
                            if (bmp == null) error = true
                        }
                    } else {
                        withContext(Dispatchers.Main) { error = true }
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { error = true }
            }
        }
    }
    // v2.6.2 — compact floating preview card (dimmed scrim + bounded 26 dp card, max 420 dp wide
    // and 76% of the screen tall — never full screen), Fit inside 18 dp rounded corners, Close ×
    // in the header and a Close pill in the action row. Tapping the scrim or Back dismisses.
    CompactImagePreviewDialog(onDismiss = onDismiss) { imageSide ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(ImagePreviewMetrics.HEADER_HEIGHT)
        ) {
            SolarIconBadge(DarlexIcons.Gallery, size = 26.dp, iconSize = 14.dp, radius = 8.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                alt.ifBlank { "Image" },
                color = Color(pal.text),
                fontWeight = FontWeight.Bold,
                fontSize = fsp(14f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            PreviewCloseButton(onDismiss = onDismiss)
        }
        Spacer(Modifier.height(ImagePreviewMetrics.ROW_GAP))
        Box(
            modifier = Modifier
                .size(imageSide)
                .clip(RoundedCornerShape(ImagePreviewMetrics.IMAGE_RADIUS))
                .background(Color(pal.bgTertiary)),
            contentAlignment = Alignment.Center
        ) {
            when {
                error -> Text("Couldn't load image.", color = Color(pal.textMuted), fontSize = fsp(13f))
                bitmap == null -> CircularProgressIndicator(color = Color(pal.accent), strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                else -> Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = alt,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }
        Spacer(Modifier.height(ImagePreviewMetrics.ROW_GAP))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().height(ImagePreviewMetrics.FOOTER_HEIGHT)
        ) {
            Spacer(Modifier.weight(1f))
            PreviewPill(
                label = "Close",
                icon = DarlexIcons.Close,
                onClick = onDismiss,
                container = Color(pal.bgTertiary),
                content = Color(pal.text)
            )
        }
    }
}

// ============================================================================
// Composer `+` modal sheet (Darlex 2.2.8 · compact gray cards v2.3.9)
// ----------------------------------------------------------------------------
// Drawn as a plain full-screen overlay inside the compose tree (no Material3
// dialog window) so the sheet slides smoothly from the very bottom
// edge of the screen, with a synchronized dimmed scrim fade. v2.3.9: the sheet
// is compact — it wraps its content (grabber + the 3 gray action cards + bottom
// padding) and only grows up to 85% of the screen when attached files show.
// Swipe down on the grabber to dismiss, tap the dimmed peek to dismiss, or
// press the physical Back button.
// ============================================================================

@Composable
private fun PlusActionCard(
    @DrawableRes icon: Int,
    title: String,
    caption: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .height(100.dp)
            .pressScale(0.95f)
            .clip(RoundedCornerShape(28.dp))
            .background(plusActionCardContainerColor())
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 13.dp)
    ) {
        SolarIcon(icon, null, Modifier.size(26.dp), tint = Color(pal.text))
        Column {
            Text(
                title,
                color = Color(pal.text),
                fontSize = fsp(12.8f),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(caption, color = Color(pal.textMuted), fontSize = fsp(11f), maxLines = 1)
        }
    }
}

@Composable
fun ComposerPlusSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    vm: DarlexViewModel,
    ui: DarlexUiState,
    onOpenCamera: () -> Unit = {}
) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val settings = ui.store.settings
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // Drag-down-to-dismiss state (px) for the grabber area.
    val drag = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableStateOf(1f) }
    var viewImage by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(visible) {
        if (visible) drag.snapTo(0f)
    }

    val attachLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                vm.addFileFromUri(uri)
            } catch (_: Exception) {
                vm.notify("Could not read that file.", "error")
            }
        }
    }

    // v2.3.5 — Upload photo: the AndroidX photo picker (no storage permission needed on Android 8–16).
    val pickPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                // v2.5.4 — importing a picked photo shows the files-review icon.
                vm.setReviewingFiles(true)
                try {
                    val img = withContext(Dispatchers.IO) {
                        val rawName = try { FileIo.displayName(ctx, uri) } catch (_: Exception) { "" }
                        val nice = if (rawName.isBlank() || !rawName.contains('.')) {
                            "Photo_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".jpg"
                        } else rawName
                        ImageIo.importImage(ctx, uri, nice)
                    }
                    if (img != null) vm.addImageAttachment(img) else vm.notify("Couldn't read that photo.", "error")
                } finally {
                    vm.setReviewingFiles(false)
                }
            }
        }
    }

    // v2.7.2 — Take photo opens Solar's own in-app camera screen (ui/InAppCameraScreen.kt)
    // instead of the OS camera app: no system camera intent launcher lives here anymore.
    // The camera screen handles CAMERA permission, CameraX capture, in-app review and the
    // existing ImageIo -> vm.addImageAttachment pipeline with no toast popup.
    val onTakePhoto: () -> Unit = {
        onDismiss()
        onOpenCamera()
    }

    val onUploadPhoto: () -> Unit = {
        onDismiss()
        try {
            pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: Exception) {
            vm.notify("Couldn't open the photo picker.", "error")
        }
    }

    BackHandler(enabled = visible) { onDismiss() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // v2.3.9 — compact wrap-content sheet capped at 85% of the screen height.
        val maxSheetHeight = maxHeight * 0.85f
        // Dimmed scrim — fades in/out in sync with the sheet slide, tap to dismiss.
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(320, easing = FastOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(250, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(flatSheetScrimColor())
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            )
        }

        // v3.4.2 — floating detached rounded sheet: wraps its content up to 85% screen height,
        // inset from left/right/bottom with all four corners on the 34 dp reference curve,
        // clearing the gesture bar + keyboard. Slides up from below (offset = its own height)
        // to its resting position and back down on exit.
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                animationSpec = tween(320, easing = FastOutSlowInEasing),
                initialOffsetY = { it }
            ),
            exit = slideOutVertically(
                animationSpec = tween(250, easing = FastOutSlowInEasing),
                targetOffsetY = { it }
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(
                    start = FlatSheetMetrics.SIDE_MARGIN_DP.dp,
                    end = FlatSheetMetrics.SIDE_MARGIN_DP.dp,
                    bottom = FlatSheetMetrics.BOTTOM_MARGIN_DP.dp
                )
        ) {
            Surface(
                shape = flatSheetShape(),
                color = flatSheetSurfaceColor(),
                contentColor = Color(pal.text),
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .onSizeChanged { sheetHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                    .graphicsLayer { translationY = drag.value }
                    .pointerInput(Unit) { detectTapGestures { } }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    // Grabber handle — drag down to dismiss.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragCancel = {
                                        scope.launch { drag.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
                                    },
                                    onDragEnd = {
                                        if (drag.value > sheetHeightPx * 0.18f || drag.value > with(density) { 120.dp.toPx() }) {
                                            onDismiss()
                                        } else {
                                            scope.launch { drag.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
                                        }
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        scope.launch { drag.snapTo((drag.value + dragAmount).coerceAtLeast(0f)) }
                                    }
                                )
                            }
                    ) {
                        FlatSheetHandle()
                    }

                    // v2.3.5 — right below the grabber: large tactile squircle action cards
                    // (100dp tall, 28dp corners, zero borders, zero shadows).
                    // v2.3.9 — all three cards share ONE neutral flat gray fill and pal.text
                    // icon/title tint (no peach, no lavender); 11dp side padding + 12.8sp bold
                    // titles with softWrap=false keep "Upload photo" on a single line.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PlusActionCard(
                            icon = DarlexIcons.Camera,
                            title = "Take photo",
                            caption = "Camera",
                            modifier = Modifier.weight(1f),
                            onClick = onTakePhoto
                        )
                        PlusActionCard(
                            icon = DarlexIcons.Gallery,
                            title = "Upload photo",
                            caption = "Gallery",
                            modifier = Modifier.weight(1f),
                            onClick = onUploadPhoto
                        )
                        PlusActionCard(
                            icon = DarlexIcons.Paperclip,
                            title = "Attach file",
                            caption = "Docs & text",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onDismiss()
                                try { attachLauncher.launch(arrayOf("*/*")) }
                                catch (_: Exception) { vm.notify("Couldn't open the file picker.", "error") }
                            }
                        )
                    }

                    // Attached previews / advanced rows only take space when present, so the
                    // compact sheet stays exactly grabber + cards + bottom padding.
                    if (ui.attachments.isNotEmpty() || settings.advancedUnlocked) Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 8.dp)
                    ) {
                        // Attached photos & files preview strip (v2.3.5)
                        if (ui.attachments.isNotEmpty()) {
                            FlatSheetSectionLabel("Attached")
                            LazyRow(
                                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(ui.attachments) { idx, a ->
                                    val img = a.image
                                    if (img != null) {
                                        Box {
                                            PhotoThumb(
                                                path = ImageIo.fileFor(ctx, img.file).absolutePath,
                                                size = 86.dp,
                                                radius = 18.dp,
                                                desc = img.name,
                                                onClick = { viewImage = ImageIo.fileFor(ctx, img.file).absolutePath to img.name }
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(pal.bgElevated))
                                                    .clickable { vm.removeAttachment(idx) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                SolarIcon(DarlexIcons.Close, "Remove ${img.name}", Modifier.size(11.dp), tint = Color(pal.text))
                                            }
                                        }
                                    } else {
                                        Column(
                                            verticalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier
                                                .width(150.dp)
                                                .height(86.dp)
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(Color(pal.bgTertiary))
                                                .clickable { vm.removeAttachment(idx) }
                                                .padding(10.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                SolarIcon(DarlexIcons.Paperclip, null, Modifier.size(14.dp), tint = Color(pal.textMuted))
                                                Spacer(Modifier.weight(1f))
                                                Box(
                                                    modifier = Modifier.size(22.dp).clip(CircleShape).background(Color(pal.bgElevated)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    SolarIcon(DarlexIcons.Close, "Remove ${a.name}", Modifier.size(10.dp), tint = Color(pal.textMuted))
                                                }
                                            }
                                            Column {
                                                Text(a.name, color = Color(pal.text), fontSize = fsp(12.5f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${(a.text.length / 1024).coerceAtLeast(1)} KB · tap × to remove", color = Color(pal.textMuted), fontSize = fsp(10.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Prompts stay hidden until advancedUnlocked is true (v2.3.5).
                        if (settings.advancedUnlocked) {
                            FlatSheetSectionLabel("Advanced")
                            FlatSheetRow(
                                icon = DarlexIcons.Prompts,
                                label = "Prompt Library",
                                supporting = "Open your saved prompts"
                            ) {
                                onDismiss()
                                vm.setPage("prompts")
                            }
                        }
                    }
                }
            }
        }
    }

    viewImage?.let { (path, name) ->
        ImageViewerDialog(path, name) { viewImage = null }
    }
}
