package app.darlex.workspace.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.darlex.workspace.R

/**
 * Darlex 2.2 icon set — real Solar icon pack (480 Design) drawables fetched from the
 * Iconify solar collection and bundled as Android VectorDrawable XML (res/drawable/solar_*.xml).
 * The UI uses the crisp "linear" 24×24 family with 1.5 stroke, plus "bold" variants and a
 * minimalist 2-bar menu vector that matches the Solar hamburger-menu stroke style.
 */
object DarlexIcons {
    // Brand / AI
    @DrawableRes val Brand = R.drawable.solar_magic_wand_3_linear
    @DrawableRes val BrandBold = R.drawable.solar_magic_wand_3_bold

    // Navigation / drawer / tabs
    @DrawableRes val Menu = R.drawable.solar_hamburger_menu_linear
    // v3.0.0 — header dashboard menu is a 2-line Solar stroke icon (24×24 viewBox, 1.5 stroke,
    // round caps, balanced 6-unit spacing) instead of the 3-line hamburger.
    @DrawableRes val MenuLines = R.drawable.solar_menu_2_linear
    @DrawableRes val Reply = R.drawable.solar_reply_linear
    @DrawableRes val TextSelection = R.drawable.solar_text_selection_linear
    @DrawableRes val Chat = R.drawable.solar_chat_round_dots_linear
    @DrawableRes val ChatBold = R.drawable.solar_chat_round_dots_bold
    @DrawableRes val ChatPlus = R.drawable.solar_chat_round_plus_linear
    @DrawableRes val Bookmark = R.drawable.solar_bookmark_linear
    @DrawableRes val BookmarkBold = R.drawable.solar_bookmark_bold
    @DrawableRes val Prompts = R.drawable.solar_magic_wand_3_linear
    @DrawableRes val PromptsBold = R.drawable.solar_magic_wand_3_bold
    @DrawableRes val Search = R.drawable.solar_magnifier_linear
    @DrawableRes val SearchBold = R.drawable.solar_magnifier_bold
    @DrawableRes val Stats = R.drawable.solar_chart_2_linear
    @DrawableRes val StatsBold = R.drawable.solar_chart_2_bold
    @DrawableRes val Tools = R.drawable.solar_tuning_2_linear
    @DrawableRes val ToolsBold = R.drawable.solar_tuning_2_bold
    @DrawableRes val Settings = R.drawable.solar_settings_linear
    @DrawableRes val SettingsBold = R.drawable.solar_settings_bold
    @DrawableRes val MoreDots = R.drawable.solar_menu_dots_linear
    @DrawableRes val MoreDotsBold = R.drawable.solar_menu_dots_bold
    @DrawableRes val MoreVert = R.drawable.solar_menu_dots_vertical_linear
    @DrawableRes val Close = R.drawable.solar_close_linear
    @DrawableRes val ArrowLeft = R.drawable.solar_arrow_left_linear
    @DrawableRes val Add = R.drawable.solar_add_linear
    @DrawableRes val ChevronDown = R.drawable.solar_alt_arrow_down_linear
    @DrawableRes val Filters = R.drawable.solar_filters_linear
    @DrawableRes val Filter = R.drawable.solar_filter_linear
    @DrawableRes val History = R.drawable.solar_history_linear
    @DrawableRes val Notes = R.drawable.solar_notes_linear

    // Top bar
    @DrawableRes val Ghost = R.drawable.solar_ghost_linear
    @DrawableRes val Sun = R.drawable.solar_sun_linear
    @DrawableRes val Moon = R.drawable.solar_moon_linear
    @DrawableRes val Bolt = R.drawable.solar_bolt_linear
    @DrawableRes val Share = R.drawable.solar_share_linear

    // Composer
    @DrawableRes val Paperclip = R.drawable.solar_paperclip_linear
    @DrawableRes val Microphone = R.drawable.solar_microphone_linear
    @DrawableRes val ArrowUp = R.drawable.solar_arrow_up_linear
    @DrawableRes val Stop = R.drawable.solar_stop_linear

    // Message actions
    @DrawableRes val Copy = R.drawable.solar_copy_linear
    @DrawableRes val Refresh = R.drawable.solar_refresh_linear
    @DrawableRes val Like = R.drawable.solar_like_linear
    @DrawableRes val Dislike = R.drawable.solar_dislike_linear
    @DrawableRes val VolumeLoud = R.drawable.solar_volume_loud_linear
    @DrawableRes val Pin = R.drawable.solar_pin_linear
    @DrawableRes val Pen = R.drawable.solar_pen_linear
    @DrawableRes val PenRound = R.drawable.solar_pen_new_round_linear
    @DrawableRes val Trash = R.drawable.solar_trash_bin_trash_linear
    @DrawableRes val TrashMinimal = R.drawable.solar_trash_bin_minimalistic_linear
    @DrawableRes val Check = R.drawable.solar_check_linear
    @DrawableRes val Info = R.drawable.solar_info_circle_linear
    @DrawableRes val Download = R.drawable.solar_download_linear
    @DrawableRes val Link = R.drawable.solar_link_linear
    @DrawableRes val Eye = R.drawable.solar_eye_linear
    @DrawableRes val ShieldLock = R.drawable.solar_shield_lock_linear
    @DrawableRes val ShieldCheck = R.drawable.solar_shield_check_linear
    @DrawableRes val Lock = R.drawable.solar_lock_keyhole_linear
    @DrawableRes val Globe = R.drawable.solar_globe_linear
    @DrawableRes val Calculator = R.drawable.solar_calculator_linear
    @DrawableRes val Document = R.drawable.solar_document_text_linear
    @DrawableRes val Folder = R.drawable.solar_folder_linear
    @DrawableRes val Palette = R.drawable.solar_palette_linear
    @DrawableRes val Clock = R.drawable.solar_clock_circle_linear
    @DrawableRes val Sliders = R.drawable.solar_slider_minimalistic_horizontal_linear
    @DrawableRes val Code = R.drawable.solar_code_linear
    @DrawableRes val Gallery = R.drawable.solar_gallery_linear
    @DrawableRes val Camera = R.drawable.solar_camera_linear
    @DrawableRes val Play = R.drawable.solar_play_linear
    @DrawableRes val Upload = R.drawable.solar_upload_linear

    // v2.9.0 — Settings sections (Connectors, Permissions, Messaging channels, Notifications,
    // Browser, Voice, App lock, Data controls, Report an issue, Help & support, Legal info)
    @DrawableRes val Plug = R.drawable.solar_plug_linear
    @DrawableRes val Hand = R.drawable.solar_hand_linear
    @DrawableRes val ChatBubble = R.drawable.solar_chat_round_linear
    @DrawableRes val Bell = R.drawable.solar_bell_linear
    @DrawableRes val Phone = R.drawable.solar_phone_linear
    // v2.9.3 — App lock now uses the genuine Solar lock-password-linear icon (was a custom draw).
    @DrawableRes val HouseLock = R.drawable.solar_lock_password_linear
    @DrawableRes val LockPassword = R.drawable.solar_lock_password_linear
    @DrawableRes val Padlock = R.drawable.solar_lock_linear
    @DrawableRes val Lifebuoy = R.drawable.solar_help_linear

    // v2.9.1 — Settings sections (Devices, Shopping, Wallet, Archived chats, Storage & data)
    // v2.9.3 — Devices is now the genuine Solar devices-linear icon; extra Solar icons for
    // the Settings sub-pages (calendar, email letter, keyboard, lock-password).
    @DrawableRes val Devices = R.drawable.solar_devices_linear
    @DrawableRes val Bag = R.drawable.solar_bag_linear
    @DrawableRes val Wallet = R.drawable.solar_wallet_linear
    @DrawableRes val Archive = R.drawable.solar_archive_linear
    @DrawableRes val Database = R.drawable.solar_database_linear
    @DrawableRes val Calendar = R.drawable.solar_calendar_linear
    @DrawableRes val Letter = R.drawable.solar_letter_linear
    @DrawableRes val Keyboard = R.drawable.solar_keyboard_linear

    // v2.9.6 — voice & sound icons (Solar pack via Iconify, 24×24 linear 1.5 stroke; the AI-call
    // button icons were removed in 3.2.0 together with the calling-to-AI feature)
    @DrawableRes val MicrophoneOff = R.drawable.solar_microphone_off_linear
    @DrawableRes val Subtitles = R.drawable.solar_subtitles_linear
    @DrawableRes val Soundwave = R.drawable.solar_soundwave_linear

    // v3.2.2 — genuine Iconify Solar pack icons for the 4-tab bottom bar: bold = active,
    // linear = inactive. chat-round-dots · document-text (News; Solar has no newspaper icon) ·
    // lightbulb (Ideas) · check-square (Tasks).
    @DrawableRes val TabChatBold = R.drawable.solar_tab_chat_bold
    @DrawableRes val TabChatLinear = R.drawable.solar_tab_chat_linear
    @DrawableRes val TabNewsBold = R.drawable.solar_tab_news_bold
    @DrawableRes val TabNewsLinear = R.drawable.solar_tab_news_linear
    @DrawableRes val TabIdeasBold = R.drawable.solar_tab_ideas_bold
    @DrawableRes val TabIdeasLinear = R.drawable.solar_tab_ideas_linear
    @DrawableRes val TabTasksBold = R.drawable.solar_tab_tasks_bold
    @DrawableRes val TabTasksLinear = R.drawable.solar_tab_tasks_linear

    // v2.9.8 — on-device memory (reuses the genuine Solar notes-linear pack icon)
    @DrawableRes val Memory = R.drawable.solar_notes_linear

    // v2.10.1 — accounts, profile, login & encrypted sync (Solar pack via Iconify, 24×24 linear)
    @DrawableRes val User = R.drawable.solar_user_linear
    @DrawableRes val UserCircle = R.drawable.solar_user_circle_linear
    @DrawableRes val Logout = R.drawable.solar_logout_linear
    @DrawableRes val CloudUpload = R.drawable.solar_cloud_upload_linear
    // v3.0.0 — home screen widgets & launcher long-press shortcuts
    @DrawableRes val Widget = R.drawable.solar_widget_linear
}

/** Material [Icon] backed by a Solar vector drawable; tint follows local content color by default. */
@Composable
fun SolarIcon(
    @DrawableRes icon: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}

/**
 * Darlex brand mark — v2.4.4 (building on v2.3.8): the app icon drawn as a real vector in a
 * Compose [Canvas], with a completely motionless container, coral background and dark head
 * silhouette — the icon itself never moves, translates, rotates or scales.
 *
 * - Idle ([active] = false): ONLY the character's white eyes and small smile animate inside the
 *   dark head (the 7-pose [FaceMotion] cycle + tap squint), exact app_icon.svg geometry.
 * - Thinking / searching ([active] = true): over ~220 ms ([GlassMotion.BLEND_MS]) the idle face
 *   cross-fades (`glassBlend` 0 → 1, eased) into the exact detective magnifying-glass artwork of
 *   app_icon_thinking.svg: left eye + smile, the magnified right eye clipped inside the moving
 *   lens circle, the metallic neck + handle, the lens glass / glare / beveled rim, and the
 *   character's hand holding the handle. The eyes and smile keep animating inside the head while
 *   the magnifying glass + neck + handle + hand ("the bit bit") sweep, tilt and bob together as
 *   one rigid piece around the hand grip ([GlassMotion.PIVOT_X], [GlassMotion.PIVOT_Y]).
 *   [searching] = true (web search) runs the wider, faster, livelier sweep.
 *
 * Geometry and colours are the exact 512×512 viewBox of the source SVGs ([FaceArt], [GlassArt]);
 * every frame is scaled once by size / 512 so the 31dp header mark and the 46dp onboarding mark
 * render identically. All motion is driven by a real frame clock (`withFrameNanos`), NOT by
 * Compose animation specs: `Animatable.animateTo` obeys Android's animator_duration_scale, so
 * with animations off / reduced on the phone it froze. Frame callbacks still arrive every
 * display refresh, so everything keeps moving even with animator_duration_scale = 0, and
 * Compose cancels the LaunchedEffect automatically when the composable leaves the screen.
 * - Anonymous / spy mode (v2.4.6, [anonymous] = true): over ~220 ms ([SpyMotion.BLEND_MS])
 *   the normal / thinking icon cross-fades (`anonBlend` 0 → 1, eased on the frame clock) into
 *   the exact spy Fedora + Wayfarer sunglasses artwork of app_icon_anonymous.svg. The outer
 *   rounded-square Canvas, coral background and rounded dark head silhouette stay completely
 *   motionless; only the hat + sunglasses (and the smile at 0.78×) peek gently inside the head
 *   and a cool glint sweeps across the diagonal lens reflections (clipped inside each lens).
 *   The spy icon stays visible even while generating (`active`), with a slightly livelier
 *   bob/gleam, so the user always sees anonymous chat mode is on.
 * - File review (v2.5.4, [reviewingFiles] = true): over ~220 ms ([FilesMotion.BLEND_MS]) the
 *   normal / thinking icon cross-fades (`filesBlend` 0 → 1, eased on the frame clock) into the
 *   exact round opaque smokey-glasses artwork with 6 floating files / folders / chart cards
 *   around the head of app_icon_files.svg. The outer rounded-square Canvas, coral background
 *   and dark head silhouette stay motionless; the orbit arcs pulse, the 6 items bob / drift /
 *   tilt out of phase, the glasses make a subtle scanning tilt/bob, diagonal glare streaks
 *   sweep across both clipped lenses, the chart cards breathe a glow and the smile breathes.
 *   Priority: anonymous (spy) > creatingImage (painter) > reviewingFiles (files) >
 *   generating/searching (detective) > idle (animated face).
 * - Creating an image (v2.5.5, [creatingImage] = true): over ~220 ms ([PainterMotion.BLEND_MS])
 *   the normal / thinking icon cross-fades (`painterBlend` 0 → 1, eased on the frame clock) into
 *   the exact painter artwork of app_icon_painter.svg: the beret-wearing character holds a
 *   paintbrush whose hand + brush make rhythmic painting sweeps / dabs, in front of an easel and
 *   raw canvas back, with a wooden palette and a paint cup. The outer rounded-square Canvas, coral
 *   background and dark head silhouette stay motionless; the brush + hand sweep / tilt (±9°),
 *   the happy eyes & smile bounce and pulse, the beret bobs, the palette sways and the paint cup
 *   shimmers.
 * - Thinking / writing / reading pages (v2.7.1): three more 220 ms cross-fades on the same
 *   frame clock. [thinking] = true shows the thinking pose of app_icon_think_pose.svg (hands
 *   resting under the chin, floating thought bubble with a living 3-dot wave, pensive eyes);
 *   [writing] = true shows the writing laptop of app_icon_writing.svg (typing hands peeking
 *   over the lid, pulsing screen glow, breathing Solar emblem, tracking eyes); [readingPages]
 *   = true shows the open-paper reading icon of app_icon_reading_page.svg (eyes scanning both
 *   pages with a blink jump, bobbing paper + hands, warm highlight sweeping down the text
 *   lines). Priority: anonymous > creatingImage > readingPages > searching > reviewingFiles >
 *   writing > thinking > idle ([brandMarkAlphas]).
 * [tappable] adds a ripple-free (indication = null) tap happy squint. [onClick] makes the mark
 * clickable with the same ripple-free (indication = null) click; [contentDescription] is its
 * accessibility description. [iconSize] is kept for call-site compatibility and unused.
 * [still] = true (v3.3.3) freezes every face/motion loop: the onboarding dialog uses it so the
 * home-page top header mark stays the only animated character.
 * The Android launcher icon is untouched — this only animates the mark drawn inside the app.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun DarlexBrandMark(
    size: Dp = 26.dp,
    iconSize: Dp = 15.dp,
    radius: Dp = 8.dp,
    active: Boolean = false,
    tappable: Boolean = false,
    searching: Boolean = false,
    anonymous: Boolean = false,
    reviewingFiles: Boolean = false,
    creatingImage: Boolean = false,
    writing: Boolean = false,
    readingPages: Boolean = false,
    thinking: Boolean = false,
    deviceActive: Boolean = false,
    listening: Boolean = false,
    still: Boolean = false,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null
) {
    var face by remember { mutableStateOf(FaceFrame()) }
    var glass by remember { mutableStateOf(GlassFrame()) }
    var glassBlend by remember { mutableFloatStateOf(0f) }
    var spy by remember { mutableStateOf(SpyFrame()) }
    var anonBlend by remember { mutableFloatStateOf(0f) }
    var files by remember { mutableStateOf(FilesFrame()) }
    var filesBlend by remember { mutableFloatStateOf(0f) }
    var painter by remember { mutableStateOf(PainterFrame()) }
    var painterBlend by remember { mutableFloatStateOf(0f) }
    var thinkPose by remember { mutableStateOf(ThinkPoseFrame()) }
    var thinkBlend by remember { mutableFloatStateOf(0f) }
    var writingPose by remember { mutableStateOf(WritingFrame()) }
    var writingBlend by remember { mutableFloatStateOf(0f) }
    var readingPose by remember { mutableStateOf(ReadingPageFrame()) }
    var readingBlend by remember { mutableFloatStateOf(0f) }
    var devicePose by remember { mutableStateOf(DeviceFrame()) }
    var deviceBlend by remember { mutableFloatStateOf(0f) }
    var listeningPose by remember { mutableStateOf(ListeningFrame()) }
    var listeningBlend by remember { mutableFloatStateOf(0f) }
    var tapProgress by remember { mutableFloatStateOf(0f) }
    var tapCount by remember { mutableIntStateOf(0) }
    val interaction = remember { MutableInteractionSource() }
    val searchingNow by rememberUpdatedState(searching)
    val activeNow by rememberUpdatedState(active)

    // Frame-clock animation: one withFrameNanos loop per mode. Never blocked or skipped by
    // animator_duration_scale, and automatically lifecycle-aware in Compose.
    // v2.7.1 — this loop now drives ONLY the shared idle/active face ([face]): the idle pose
    // state machine when idle and the lively scanning face while generating (used by the
    // detective searching layer). The detective glass blend moved to its own `searching` loop.
    LaunchedEffect(active, still) {
        // v3.3.3 — [still] draws a completely frozen character (used by the onboarding dialog):
        // the only animated character in Solar is the home-page top header mark.
        if (still) {
            face = FaceFrame()
            return@LaunchedEffect
        }
        if (active) {
            // Active face loop: lively left ↔ right scanning, bounce, occasional blink and a
            // gentle talking/thinking smile pulse (used by the detective searching glass).
            var origin = 0L
            while (true) {
                val ns = withFrameNanos { it }
                if (origin == 0L) origin = ns
                val elapsedMs = (ns - origin) / 1_000_000L
                val phase = (elapsedMs % FaceMotion.ACTIVE_PERIOD_MS).toFloat() / FaceMotion.ACTIVE_PERIOD_MS
                face = FaceMotion.activeFrame(phase)
            }
        } else {
            // Idle state machine: Look Left-Right → Blink → Corner Look & Shake → Look Up-Down →
            // Double Blink → Happy Smile → Curious Peek, with a short 250 ms rest between poses.
            var poseIndex = 0
            var pose = FaceMotion.cycle[0]
            var variant = 0
            var cornerCount = 0
            var peekCount = 0
            var startNs = 0L
            var durationMs = FaceMotion.durationMs(pose)
            var pausing = false
            while (true) {
                val ns = withFrameNanos { it }
                if (startNs == 0L) startNs = ns
                val elapsedMs = (ns - startNs) / 1_000_000f
                if (!pausing) {
                    val p = (elapsedMs / durationMs).coerceIn(0f, 1f)
                    face = FaceMotion.frame(pose, p, variant)
                    if (p >= 1f) {
                        pausing = true
                        startNs = ns
                        face = FaceFrame()
                    }
                } else if (elapsedMs >= FaceMotion.POSE_PAUSE_MS) {
                    poseIndex = (poseIndex + 1) % FaceMotion.cycle.size
                    pose = FaceMotion.cycle[poseIndex]
                    variant = when (pose) {
                        FacePose.CORNER_LOOK_SHAKE -> {
                            val c = cornerCount % 4
                            cornerCount = c + 1
                            c
                        }
                        FacePose.CURIOUS_PEEK -> {
                            val c = peekCount % 2
                            peekCount = c + 1
                            c
                        }
                        else -> 0
                    }
                    durationMs = FaceMotion.durationMs(pose)
                    startNs = ns
                    pausing = false
                    face = FaceMotion.frame(pose, 0f, variant)
                }
            }
        }
    }

    // v2.7.1 — detective (web search) frame loop: one withFrameNanos loop per toggle that eases
    // the cross-fade (`glassBlend` 0 → 1 over ~220 ms, smoothstep) between the normal/thinking
    // icon and the exact detective magnifying-glass artwork of app_icon_thinking.svg, then
    // drives the faster, wider web-search sweep. Frame clock only (never animateTo / Animatable).
    LaunchedEffect(searching) {
        if (!searching && glassBlend <= 0f) {
            glass = GlassFrame()
            return@LaunchedEffect
        }
        val blendFrom = glassBlend
        val blendTo = if (searching) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var glassPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / GlassMotion.BLEND_MS).coerceIn(0f, 1f)
            glassBlend = blendFrom + (blendTo - blendFrom) * GlassMotion.easeBlend(blendP)
            if (searching) {
                val isSearch = searchingNow
                if (lastNs != 0L) {
                    glassPhase = (glassPhase + (ns - lastNs) / 1_000_000f / GlassMotion.periodMs(isSearch)) % 1f
                }
                lastNs = ns
                glass = GlassMotion.activeFrame(glassPhase, isSearch)
            }
            if (!searching && blendP >= 1f) break
        }
        if (!searching) glass = GlassFrame()
    }

    // v2.7.1 — thinking-pose frame loop: ~220 ms cross-fade (`thinkingBlend`) into the exact
    // thinking artwork of app_icon_think_pose.svg (hands under chin, thought bubble with a
    // living 3-dot wave, thoughtful glance). Frame clock only (never animateTo / Animatable).
    LaunchedEffect(thinking) {
        if (!thinking && thinkBlend <= 0f) {
            thinkPose = ThinkPoseFrame()
            return@LaunchedEffect
        }
        val blendFrom = thinkBlend
        val blendTo = if (thinking) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var thinkPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / ThinkPoseMotion.BLEND_MS).coerceIn(0f, 1f)
            thinkBlend = blendFrom + (blendTo - blendFrom) * ThinkPoseMotion.easeBlend(blendP)
            if (thinking) {
                if (lastNs != 0L) {
                    thinkPhase = (thinkPhase + (ns - lastNs) / 1_000_000f / ThinkPoseMotion.PERIOD_MS) % 1f
                }
                lastNs = ns
                thinkPose = ThinkPoseMotion.frame(thinkPhase)
            }
            if (!thinking && blendP >= 1f) break
        }
        if (!thinking) thinkPose = ThinkPoseFrame()
    }

    // v2.7.1 — writing-laptop frame loop: ~220 ms cross-fade (`writingBlend`) into the exact
    // writing artwork of app_icon_writing.svg (alternating typing hands behind the lid, screen
    // glow pulse, breathing Solar emblem, tracking eyes). Frame clock only.
    LaunchedEffect(writing) {
        if (!writing && writingBlend <= 0f) {
            writingPose = WritingFrame()
            return@LaunchedEffect
        }
        val blendFrom = writingBlend
        val blendTo = if (writing) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var writingPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / WritingMotion.BLEND_MS).coerceIn(0f, 1f)
            writingBlend = blendFrom + (blendTo - blendFrom) * WritingMotion.easeBlend(blendP)
            if (writing) {
                if (lastNs != 0L) {
                    writingPhase = (writingPhase + (ns - lastNs) / 1_000_000f / WritingMotion.PERIOD_MS) % 1f
                }
                lastNs = ns
                writingPose = WritingMotion.frame(writingPhase)
            }
            if (!writing && blendP >= 1f) break
        }
        if (!writing) writingPose = WritingFrame()
    }

    // v2.7.1 — reading-page frame loop: ~220 ms cross-fade (`readingBlend`) into the exact
    // open-paper reading artwork of app_icon_reading_page.svg (eyes scanning both pages with a
    // blink jump, bobbing paper + hands, warm highlight down the text lines). Frame clock only.
    LaunchedEffect(readingPages) {
        if (!readingPages && readingBlend <= 0f) {
            readingPose = ReadingPageFrame()
            return@LaunchedEffect
        }
        val blendFrom = readingBlend
        val blendTo = if (readingPages) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var readingPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / ReadingPageMotion.BLEND_MS).coerceIn(0f, 1f)
            readingBlend = blendFrom + (blendTo - blendFrom) * ReadingPageMotion.easeBlend(blendP)
            if (readingPages) {
                if (lastNs != 0L) {
                    readingPhase = (readingPhase + (ns - lastNs) / 1_000_000f / ReadingPageMotion.PERIOD_MS) % 1f
                }
                lastNs = ns
                readingPose = ReadingPageMotion.frame(readingPhase)
            }
            if (!readingPages && blendP >= 1f) break
        }
        if (!readingPages) readingPose = ReadingPageFrame()
    }

    // v2.8.0 — device (phone) frame loop: ~220 ms cross-fade (`deviceBlend`) into the exact
    // device artwork of app_icon_device.svg (orbit arcs breathing, phone + hands bob/tilt,
    // screen glow pulse, breathing emblem and the 3 floating frosted-glass icons — Phone call,
    // Message bubble, Calendar — floating out of phase while the eyes glance at the phone).
    // Frame clock only (never animateTo / Animatable).
    LaunchedEffect(deviceActive) {
        if (!deviceActive && deviceBlend <= 0f) {
            devicePose = DeviceFrame()
            return@LaunchedEffect
        }
        val blendFrom = deviceBlend
        val blendTo = if (deviceActive) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var devicePhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / DeviceMotion.BLEND_MS).coerceIn(0f, 1f)
            deviceBlend = blendFrom + (blendTo - blendFrom) * DeviceMotion.easeBlend(blendP)
            if (deviceActive) {
                if (lastNs != 0L) {
                    devicePhase = (devicePhase + (ns - lastNs) / 1_000_000f / DeviceMotion.PERIOD_MS) % 1f
                }
                lastNs = ns
                devicePose = DeviceMotion.frame(devicePhase)
            }
            if (!deviceActive && blendP >= 1f) break
        }
        if (!deviceActive) devicePose = DeviceFrame()
    }

    // v2.8.1 — listening (cupped hands + sound waves) frame loop: ~220 ms cross-fade
    // (`listeningBlend`) into the exact listening artwork of app_icon_listening.svg (the 3
    // sound-wave arcs per side ripple outward inner → outer with a tiny radial swell, the 4
    // sparkle dots twinkle out of phase, the cupped hands open slightly and bob, and the eyes
    // blink occasionally with a warm attentive smile). Frame clock only (never animateTo).
    LaunchedEffect(listening) {
        if (!listening && listeningBlend <= 0f) {
            listeningPose = ListeningFrame()
            return@LaunchedEffect
        }
        val blendFrom = listeningBlend
        val blendTo = if (listening) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var listeningPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / ListeningMotion.BLEND_MS).coerceIn(0f, 1f)
            listeningBlend = blendFrom + (blendTo - blendFrom) * ListeningMotion.easeBlend(blendP)
            if (listening) {
                if (lastNs != 0L) {
                    listeningPhase = (listeningPhase + (ns - lastNs) / 1_000_000f / ListeningMotion.PERIOD_MS) % 1f
                }
                lastNs = ns
                listeningPose = ListeningMotion.frame(listeningPhase)
            }
            if (!listening && blendP >= 1f) break
        }
        if (!listening) listeningPose = ListeningFrame()
    }

    // v2.4.6 — anonymous (spy) mode frame loop: one withFrameNanos loop per toggle that eases
    // the cross-fade (`anonBlend` 0 → 1 over ~220 ms, smoothstep) between the normal/thinking
    // icon and the spy Fedora + Wayfarer sunglasses artwork, then drives the subtle peek, the
    // smile breathing curve and the cool lens glint sweep. Runs on the frame clock (never
    // animateTo / Animatable), so Android's reduced-motion setting cannot freeze it. When
    // anonymous turns off, the spy icon fades back out and the loop ends.
    LaunchedEffect(anonymous) {
        if (!anonymous && anonBlend <= 0f) {
            spy = SpyFrame()
            return@LaunchedEffect
        }
        val blendFrom = anonBlend
        val blendTo = if (anonymous) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var spyPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / SpyMotion.BLEND_MS).coerceIn(0f, 1f)
            anonBlend = blendFrom + (blendTo - blendFrom) * SpyMotion.easeBlend(blendP)
            if (anonymous) {
                val isActive = activeNow
                if (lastNs != 0L) {
                    spyPhase = (spyPhase + (ns - lastNs) / 1_000_000f / SpyMotion.periodMs(isActive)) % 1f
                }
                lastNs = ns
                spy = SpyMotion.frame(spyPhase, isActive)
            }
            if (!anonymous && blendP >= 1f) break
        }
        if (!anonymous) spy = SpyFrame()
    }

    // v2.5.4 — file-review frame loop: one withFrameNanos loop per toggle that eases the
    // cross-fade (`filesBlend` 0 → 1 over ~220 ms, smoothstep) between the normal/thinking
    // icon and the floating files + round opaque smokey-glasses artwork, then drives the
    // out-of-phase bob / drift / tilt of all 6 floating items, the orbit-arc pulse, the
    // glasses scanning tilt/bob, the glare sweep across both clipped lenses, the chart-card
    // glow pulse and the breathing smile. Frame clock only (never animateTo / Animatable), so
    // Android's reduced-motion setting cannot freeze it.
    LaunchedEffect(reviewingFiles) {
        if (!reviewingFiles && filesBlend <= 0f) {
            files = FilesFrame()
            return@LaunchedEffect
        }
        val blendFrom = filesBlend
        val blendTo = if (reviewingFiles) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var filesPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / FilesMotion.BLEND_MS).coerceIn(0f, 1f)
            filesBlend = blendFrom + (blendTo - blendFrom) * FilesMotion.easeBlend(blendP)
            if (reviewingFiles) {
                if (lastNs != 0L) {
                    filesPhase = (filesPhase + (ns - lastNs) / 1_000_000f / FilesMotion.PERIOD_MS) % 1f
                }
                lastNs = ns
                files = FilesMotion.frame(filesPhase)
            }
            if (!reviewingFiles && blendP >= 1f) break
        }
        if (!reviewingFiles) files = FilesFrame()
    }

    // v2.5.5 — painter (image creation) frame loop: one withFrameNanos loop per toggle that
    // eases the cross-fade (`painterBlend` 0 → 1 over ~220 ms, smoothstep) between the
    // normal/thinking icon and the painter artwork, then drives the rhythmic brush / hand
    // sweeps and ±9° tilt, the joyful eyes & smile bounce / pulse, the beret bob, the palette
    // sway and the paint-cup shimmer. Frame clock only (never animateTo / Animatable), so
    // Android's reduced-motion setting cannot freeze it.
    LaunchedEffect(creatingImage) {
        if (!creatingImage && painterBlend <= 0f) {
            painter = PainterFrame()
            return@LaunchedEffect
        }
        val blendFrom = painterBlend
        val blendTo = if (creatingImage) 1f else 0f
        var blendStartNs = 0L
        var lastNs = 0L
        var painterPhase = 0f
        while (true) {
            val ns = withFrameNanos { it }
            if (blendStartNs == 0L) blendStartNs = ns
            val blendP = ((ns - blendStartNs) / 1_000_000f / PainterMotion.BLEND_MS).coerceIn(0f, 1f)
            painterBlend = blendFrom + (blendTo - blendFrom) * PainterMotion.easeBlend(blendP)
            if (creatingImage) {
                if (lastNs != 0L) {
                    painterPhase = (painterPhase + (ns - lastNs) / 1_000_000f / PainterMotion.PERIOD_MS) % 1f
                }
                lastNs = ns
                painter = PainterMotion.frame(painterPhase)
            }
            if (!creatingImage && blendP >= 1f) break
        }
        if (!creatingImage) painter = PainterFrame()
    }

    // Tap burst — instant happy squint, layered on top of the current pose (frame clock).
    LaunchedEffect(tapCount, still) {
        if (still) return@LaunchedEffect
        if (tapCount > 0) {
            var startNs = 0L
            while (true) {
                val ns = withFrameNanos { it }
                if (startNs == 0L) startNs = ns
                val p = ((ns - startNs) / 1_000_000f / FaceMotion.TAP_DURATION_MS).coerceIn(0f, 1f)
                tapProgress = p
                if (p >= 1f) break
            }
            tapProgress = 0f
        }
    }

    // The outer Canvas is completely stationary: fixed size, rounded clip, no graphicsLayer,
    // no translation / rotation / scale on the container. Only the eyes and smile (idle), and
    // the detective magnifying glass with the hand (active) move inside the dark head, in
    // 512×512 viewBox space scaled by size / 512. In anonymous mode the spy hat + sunglasses
    // and smile move inside the head while the background and head silhouette stay still.
    // A ripple-free (indication = null) click toggles anonymous mode via [onClick].
    Canvas(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .then(
                if (tappable || onClick != null) Modifier.clickable(
                    interactionSource = interaction,
                    indication = null
                ) {
                    if (tappable) tapCount++
                    onClick?.invoke()
                } else Modifier
            )
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else Modifier
            )
    ) {
        val s = this.size.minDimension / 512f
        val f = FaceMotion.combine(face, FaceMotion.tapFrame(tapProgress))
        val anon = anonBlend.coerceIn(0f, 1f)
        val normalAlpha = 1f - anon
        // v2.7.1 — strict priority order: anonymous (spy) > creatingImage (painter) >
        // readingPages (open paper) > searching (detective glass) > reviewingFiles (files +
        // glasses) > writing (laptop) > thinking (thinking pose) > idle (animated face).
        val alphas = brandMarkAlphas(anonBlend = anon, deviceBlend = deviceBlend, listeningBlend = listeningBlend, painterBlend = painterBlend, filesBlend = filesBlend, glassBlend = glassBlend, readingBlend = readingBlend, writingBlend = writingBlend, thinkingBlend = thinkBlend)
        scale(s, s, pivot = Offset.Zero) {
            // STATIC Layer 1 — coral background: vertical gradient #FF8364 (y 0) → #FF6D4D (y 0.55).
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFF8364), Color(0xFFFF6D4D)),
                    startY = 0f,
                    endY = 0.55f * 512f
                ),
                topLeft = Offset.Zero,
                size = Size(512f, 512f)
            )
            // NORMAL / FILES / THINKING layers (alpha normalAlpha = 1 - anonBlend) — fade out
            // while the spy icon fades in.
            if (normalAlpha > 0f) {
                // FILES back layer (v2.5.4, alpha alphas.files) — orbit arcs + top 4 floating
                // items sit BEHIND the dark head silhouette, exactly like app_icon_files.svg.
                if (alphas.files > 0f) drawFilesBack(files, alphas.files)
                // LISTENING back layer (v2.8.1, alpha alphas.listening) — the sound-wave arcs and
                // sparkle dots sit BEHIND the dark head silhouette, exactly like app_icon_listening.svg.
                if (alphas.listening > 0f) drawListeningBack(listeningPose, alphas.listening)
                // STATIC Layer 2 — dark silhouette & hair tuft: exact cubic Bézier path, #0E0505 →
                // #1E0807 → #3B0D0B → #4A110E over the path's own bounding box (y 42..522).
                drawPath(
                    path = FaceArt.head,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF0E0505), Color(0xFF1E0807), Color(0xFF3B0D0B), Color(0xFF4A110E)),
                        startY = 42f,
                        endY = 522f
                    ),
                    alpha = normalAlpha
                )
                // PAINTER layer (v2.5.5, alpha alphas.painter = painterBlend * (1 - anon)) — the
                // beret, happy eyes & smile, palette, easel/canvas, paint cup and the sweeping
                // brush + hand of app_icon_painter.svg, on top of the head silhouette.
                if (alphas.painter > 0f) drawPainterMark(painter, alphas.painter)
                // IDLE Layer 3 (alpha alphas.idle = (1 - glassBlend) * (1 - filesBlend) * normalAlpha)
                // — ONLY the white eyes and the small smile move.
                val idleAlpha = alphas.idle
                if (idleAlpha > 0f) {
                    val eyeBrush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2DADB)),
                        startY = 292f,
                        endY = 368f
                    )
                    withTransform({ translate(left = f.tx, top = f.ty) }) {
                        withTransform({ scale(scaleX = f.eyeScaleX, scaleY = f.eyeScaleYLeft, pivot = FaceArt.LEFT_EYE_PIVOT) }) {
                            drawPath(path = FaceArt.leftEye, brush = eyeBrush, alpha = idleAlpha)
                        }
                        withTransform({ scale(scaleX = f.eyeScaleX, scaleY = f.eyeScaleYRight, pivot = FaceArt.RIGHT_EYE_PIVOT) }) {
                            drawPath(path = FaceArt.rightEye, brush = eyeBrush, alpha = idleAlpha)
                        }
                    }
                    withTransform({
                        translate(
                            left = f.tx * FaceMotion.MOUTH_DEPTH,
                            top = f.ty * FaceMotion.MOUTH_DEPTH + f.mouthShakeY
                        )
                        scale(scaleX = f.mouthScaleX, scaleY = 1f, pivot = FaceArt.MOUTH_PIVOT)
                    }) {
                        drawPath(
                            path = FaceArt.smilePath(f.mouthCurveOffset),
                            brush = Brush.verticalGradient(
                                colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2DADB)),
                                startY = 355f,
                                endY = 368f
                            ),
                            alpha = idleAlpha,
                            style = Stroke(width = 17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
                // THINKING layer (v2.7.1, alpha alphas.thinking) — hands under the chin, floating
                // thought bubble with a living 3-dot wave and a pensive glance (app_icon_think_pose.svg).
                if (alphas.thinking > 0f) drawThinkPoseMark(thinkPose, alphas.thinking)
                // WRITING layer (v2.7.1, alpha alphas.writing) — alternating typing hands behind
                // the laptop lid, pulsing screen glow and breathing Solar emblem (app_icon_writing.svg).
                if (alphas.writing > 0f) drawWritingMark(writingPose, alphas.writing)
                // READING-PAGE layer (v2.7.1, alpha alphas.reading) — eyes scanning the open cream
                // paper held with both hands, bobbing page + hands, highlight sweep (app_icon_reading_page.svg).
                if (alphas.reading > 0f) drawReadingPageMark(readingPose, alphas.reading)
                // DEVICE layer (v2.8.0, alpha alphas.device) — the smartphone held toward the
                // character with orbit arcs, pulsing screen glow, hands + phone bob/tilt, breathing
                // emblem and the 3 floating frosted-glass icons (app_icon_device.svg).
                if (alphas.device > 0f) drawDeviceMark(devicePose, alphas.device)
                // LISTENING front layer (v2.8.1, alpha alphas.listening) — eyes looking softly forward
                // with an occasional blink, warm attentive smile and both cupped hands opening / bobbing
                // (app_icon_listening.svg).
                if (alphas.listening > 0f) drawListeningFront(listeningPose, alphas.listening)
                // ACTIVE Layer 4 (alpha glassBlend) — detective magnifying-glass artwork (v2.4.4),
                // shown while the AI searches the web ("Searching web…").
                if (alphas.glass > 0f) {
                    drawDetectiveMark(f, glass, alphas.glass)
                }
                // FILES front layer (v2.5.4, alpha alphas.files) — smile, opaque smokey glasses
                // with glare sweep and the lower two floating items sit IN FRONT of the head,
                // exactly like app_icon_files.svg.
                if (alphas.files > 0f) drawFilesFront(files, alphas.files)
            }
            // ANONYMOUS Layer 5 (alpha anonBlend) — spy Fedora + Wayfarer sunglasses artwork
            // (v2.4.6). Highest priority: stays visible even while generating or reviewing
            // files so the user always sees anonymous chat mode is on.
            if (alphas.spy > 0f) {
                drawSpyMark(spy, alphas.spy)
            }
        }
    }
}

/**
 * v2.4.4 — detective "thinking / searching" layers of app_icon_thinking.svg, drawn with the
 * eyes/smile [FaceFrame] and the moving magnifying glass [GlassFrame] in 512×512 viewBox units.
 * Every layer is faded by [alpha] (= glassBlend) so the idle face cross-fades into it.
 *
 * The magnifying glass, metallic neck, handle and the character's hand are ONE rigid group that
 * translates by (lensTx, lensTy) and tilts by lensRot around the hand grip; the lens circle clip
 * ([GlassArt.lensClip]) moves with the group so the magnified right eye always stays cleanly
 * inside the circular glass frame. The head, background and outer frame never move.
 */
private fun DrawScope.drawDetectiveMark(f: FaceFrame, g: GlassFrame, alpha: Float) {
    // Facial features on the head — left eye + smile (same face motion as the idle mark).
    withTransform({ translate(left = f.tx, top = f.ty) }) {
        withTransform({ scale(scaleX = f.eyeScaleX, scaleY = f.eyeScaleYLeft, pivot = GlassArt.LEFT_EYE_PIVOT) }) {
            drawPath(path = GlassArt.leftEye, brush = GlassArt.eyeLeftBrush, alpha = alpha)
        }
    }
    withTransform({
        translate(
            left = f.tx * FaceMotion.MOUTH_DEPTH,
            top = f.ty * FaceMotion.MOUTH_DEPTH + f.mouthShakeY
        )
        scale(scaleX = f.mouthScaleX, scaleY = 1f, pivot = GlassArt.MOUTH_PIVOT)
    }) {
        drawPath(
            path = GlassArt.smilePath(f.mouthCurveOffset),
            brush = GlassArt.smileBrush,
            alpha = alpha,
            style = Stroke(width = 17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    // Magnifying glass + neck + handle + hand: ONE rigid group ("the bit bit") that moves.
    withTransform({
        translate(left = g.lensTx, top = g.lensTy)
        rotate(degrees = g.lensRot, pivot = Offset(GlassMotion.PIVOT_X, GlassMotion.PIVOT_Y))
    }) {
        // Magnified right eye — clipped inside the moving lens circle (cx 386, cy 306, r 82).
        clipPath(GlassArt.lensClip) {
            withTransform({
                translate(left = f.tx * 0.35f, top = f.ty * 0.35f)
                scale(scaleX = f.eyeScaleX, scaleY = f.eyeScaleYRight, pivot = GlassArt.RIGHT_EYE_PIVOT)
            }) {
                drawPath(path = GlassArt.rightEye, brush = GlassArt.eyeBigBrush, alpha = alpha)
            }
        }
        // Metallic neck connector + handle (exact SVG rotate(18 354 398)).
        withTransform({ rotate(degrees = 18f, pivot = Offset(354f, 398f)) }) {
            drawRoundRect(
                brush = GlassArt.neckOuterBrush, topLeft = Offset(342f, 382f), size = Size(24f, 32f),
                cornerRadius = CornerRadius(4f), alpha = alpha
            )
            drawRoundRect(
                brush = GlassArt.neckInnerBrush, topLeft = Offset(339f, 408f), size = Size(30f, 8f),
                cornerRadius = CornerRadius(3f), alpha = alpha
            )
            drawRoundRect(
                brush = GlassArt.handleBrush, topLeft = Offset(340f, 416f), size = Size(28f, 120f),
                cornerRadius = CornerRadius(10f), alpha = alpha
            )
            // Handle subtle rim highlight — #FFFFFF alpha 0.16.
            drawRoundRect(
                color = Color.White, topLeft = Offset(345f, 418f), size = Size(4f, 114f),
                cornerRadius = CornerRadius(2f), alpha = 0.16f * alpha
            )
        }
        // Lens glass interior tint (radialGradient lens-tint).
        drawCircle(brush = GlassArt.lensTintBrush, radius = 82f, center = Offset(386f, 306f), alpha = alpha)
        // Top curved lens reflection (lens-glare) + white specular ellipse (alpha 0.32, rotate -18°).
        clipPath(GlassArt.lensClip) {
            drawPath(path = GlassArt.glare, brush = GlassArt.glareBrush, alpha = alpha)
            withTransform({ rotate(degrees = -18f, pivot = Offset(362f, 256f)) }) {
                drawOval(color = Color.White, topLeft = Offset(334f, 245f), size = Size(56f, 22f), alpha = 0.32f * alpha)
            }
        }
        // Outer beveled metallic frame (r 86, stroke 14) + inner beveled ring (r 79, stroke 3).
        drawCircle(
            brush = GlassArt.rimOuterBrush, radius = 86f, center = Offset(386f, 306f),
            style = Stroke(width = 14f), alpha = alpha
        )
        drawCircle(
            brush = GlassArt.rimInnerBrush, radius = 79f, center = Offset(386f, 306f),
            style = Stroke(width = 3f), alpha = alpha
        )
        // Character hand holding the handle — base extended to y = 565 (below the bottom clip)
        // so upward sweeps never detach it from the bottom edge of the icon.
        drawPath(path = GlassArt.hand, brush = GlassArt.handBrush, alpha = alpha)
        drawPath(
            path = GlassArt.handHighlight, color = Color(0xFF785046),
            alpha = 0.4f * alpha, style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
}

/**
 * v2.4.6 — anonymous (spy) mode layers of app_icon_anonymous.svg, drawn in 512×512 viewBox
 * units and faded by [alpha] (= anonBlend) so the normal/thinking icon cross-fades into it.
 *
 * The outer rounded-square Canvas, coral background and rounded dark head silhouette NEVER
 * move. Inside the head the spy Fedora hat and Wayfarer sunglasses peek gently left ↔ right
 * and bob slightly ([SpyFrame.tx], [SpyFrame.ty]); the small smile trails at 0.78× depth with
 * a gentle breathing curve ([SpyFrame.smileCurve]); and a cool glint band sweeps across the
 * diagonal lens reflections, clipped inside each lens ([SpyFrame.glintTx],
 * [SpyFrame.glintAlpha]).
 */
private fun DrawScope.drawSpyMark(s: SpyFrame, alpha: Float) {
    // STATIC rounded dark head silhouette (app_icon_anonymous.svg head-grad).
    drawPath(path = SpyArt.head, brush = SpyArt.headBrush, alpha = alpha)

    // Spy Fedora hat — peeks / bobs with the sunglasses inside the head.
    withTransform({ translate(left = s.tx, top = s.ty) }) {
        drawPath(path = SpyArt.crown, brush = SpyArt.crownBrush, alpha = alpha)
        // Left & right crown dents: rotate(∓14°) around the ellipse centre, radial dent-grad
        // (objectBoundingBox ellipse 34×44 mapped with a 44/34 vertical scale).
        withTransform({
            rotate(degrees = -14f, pivot = Offset(182f, 108f))
            scale(scaleX = 1f, scaleY = 44f / 34f, pivot = Offset(182f, 108f))
        }) {
            drawCircle(brush = SpyArt.dentBrush, radius = 34f, center = Offset(182f, 101.2f), alpha = alpha)
        }
        withTransform({
            rotate(degrees = 14f, pivot = Offset(330f, 108f))
            scale(scaleX = 1f, scaleY = 44f / 34f, pivot = Offset(330f, 108f))
        }) {
            drawCircle(brush = SpyArt.dentBrush, radius = 34f, center = Offset(330f, 101.2f), alpha = alpha)
        }
        // Top centre crease highlight (#6B5F5E, alpha 0.45, stroke 3 round cap).
        drawPath(
            path = SpyArt.crease, color = Color(0xFF6B5F5E), alpha = 0.45f * alpha,
            style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Ribbon band + brim + subtle brim edge rim highlight (#594E4D, alpha 0.5, stroke 3).
        drawPath(path = SpyArt.ribbon, brush = SpyArt.ribbonBrush, alpha = alpha)
        drawPath(path = SpyArt.brim, brush = SpyArt.brimBrush, alpha = alpha)
        drawPath(
            path = SpyArt.brimRim, color = Color(0xFF594E4D), alpha = 0.5f * alpha,
            style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    // Small smile — trails the peek at 0.78× with a gentle breathing curve (stroke 18 round).
    withTransform({
        translate(left = s.tx * SpyMotion.SMILE_DEPTH, top = s.ty * SpyMotion.SMILE_DEPTH)
    }) {
        drawPath(
            path = SpyArt.smilePath(s.smileCurve),
            brush = SpyArt.smileBrush,
            alpha = alpha,
            style = Stroke(width = 18f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    // Wayfarer spy sunglasses — peeks / bobs with the hat.
    withTransform({ translate(left = s.tx, top = s.ty) }) {
        // Frame fill (frame-grad) + subtle rim stroke (#6B6362, width 1.5, alpha 0.35).
        drawPath(path = SpyArt.frame, brush = SpyArt.frameBrush, alpha = alpha)
        drawPath(
            path = SpyArt.frame, color = Color(0xFF6B6362), alpha = 0.35f * alpha,
            style = Stroke(width = 1.5f)
        )
        // Left / right hinge rivets (#E6E1E0, alpha 0.85, ellipse 6×3).
        drawOval(color = Color(0xFFE6E1E0), topLeft = Offset(64f, 265f), size = Size(12f, 6f), alpha = 0.85f * alpha)
        drawOval(color = Color(0xFFE6E1E0), topLeft = Offset(436f, 265f), size = Size(12f, 6f), alpha = 0.85f * alpha)
        // Left lens (lens-grad) + diagonal reflections clipped to left-lens-clip + glint sweep.
        drawPath(path = SpyArt.leftLens, brush = SpyArt.leftLensBrush, alpha = alpha)
        clipPath(SpyArt.leftLensClip) {
            drawPath(path = SpyArt.leftShine1, brush = SpyArt.leftShineBrush1, alpha = alpha)
            drawPath(path = SpyArt.leftShine2, brush = SpyArt.leftShineBrush2, alpha = alpha)
            if (s.glintAlpha > 0f) {
                withTransform({ translate(left = s.glintTx, top = 0f) }) {
                    drawPath(path = SpyArt.leftShine1, color = SpyArt.glintColor, alpha = s.glintAlpha * alpha)
                    drawPath(path = SpyArt.leftShine2, color = SpyArt.glintColor, alpha = s.glintAlpha * alpha)
                }
            }
        }
        // Right lens (lens-grad) + diagonal reflections clipped to right-lens-clip + glint sweep.
        drawPath(path = SpyArt.rightLens, brush = SpyArt.rightLensBrush, alpha = alpha)
        clipPath(SpyArt.rightLensClip) {
            drawPath(path = SpyArt.rightShine1, brush = SpyArt.rightShineBrush1, alpha = alpha)
            drawPath(path = SpyArt.rightShine2, brush = SpyArt.rightShineBrush2, alpha = alpha)
            if (s.glintAlpha > 0f) {
                withTransform({ translate(left = s.glintTx, top = 0f) }) {
                    drawPath(path = SpyArt.rightShine1, color = SpyArt.glintColor, alpha = s.glintAlpha * alpha)
                    drawPath(path = SpyArt.rightShine2, color = SpyArt.glintColor, alpha = s.glintAlpha * alpha)
                }
            }
        }
    }
}

/**
 * Exact 512×512 viewBox geometry of the Darlex icon (app_icon.svg): the dark head silhouette with
 * its hair tuft, the two half-moon white eyes and the small smile stroke. Static paths are built
 * once; the smile path is rebuilt per frame only because [FaceMotion.mouthCurveOffset] moves its
 * two Bézier control points deeper (happy) or flatter (curious).
 */
private object FaceArt {
    /** Eyes scale around their top eyelid line (y = 292) and each eye's own centre x. */
    val LEFT_EYE_PIVOT = Offset(151f, 292f)
    val RIGHT_EYE_PIVOT = Offset(361f, 292f)
    /** The smile scales around its centre. */
    val MOUTH_PIVOT = Offset(256f, 355f)

    val head: Path = Path().apply {
        moveTo(-10f, 218f)
        cubicTo(35f, 162f, 102f, 126f, 178f, 122f)
        cubicTo(182f, 88f, 198f, 44f, 232f, 42f)
        cubicTo(256f, 41f, 270f, 60f, 272f, 78f)
        cubicTo(286f, 68f, 308f, 66f, 326f, 84f)
        cubicTo(340f, 99f, 344f, 124f, 344f, 148f)
        cubicTo(418f, 164f, 474f, 198f, 522f, 252f)
        lineTo(522f, 522f)
        lineTo(-10f, 522f)
        close()
    }

    val leftEye: Path = Path().apply {
        moveTo(88f, 308f)
        cubicTo(84f, 300f, 92f, 292f, 104f, 292f)
        lineTo(198f, 292f)
        cubicTo(210f, 292f, 218f, 300f, 214f, 310f)
        cubicTo(206f, 346f, 180f, 368f, 148f, 368f)
        cubicTo(118f, 368f, 94f, 342f, 88f, 308f)
        close()
    }

    val rightEye: Path = Path().apply {
        moveTo(298f, 310f)
        cubicTo(294f, 300f, 302f, 292f, 314f, 292f)
        lineTo(408f, 292f)
        cubicTo(420f, 292f, 428f, 300f, 424f, 308f)
        cubicTo(418f, 342f, 394f, 368f, 364f, 368f)
        cubicTo(332f, 368f, 306f, 346f, 298f, 310f)
        close()
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(236f, 355f)
        cubicTo(238f, 372f + curveOffset, 274f, 372f + curveOffset, 276f, 355f)
    }
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the detective thinking / searching
 * artwork (app_icon_thinking.svg, v2.4.4). Built once; paths are only re-drawn with transforms.
 * Gradient start/end map each SVG `objectBoundingBox` gradient onto the element's own bounding
 * box in viewBox units (exactly what the SVG renderer does).
 */
private object GlassArt {
    /** Left eye scales around its eyelid line (y = 292) and its own centre x. */
    val LEFT_EYE_PIVOT = Offset(143f, 292f)
    /** The magnified right eye scales around its top eyelid line (y = 288). */
    val RIGHT_EYE_PIVOT = Offset(384f, 288f)
    /** The smile scales around its centre. */
    val MOUTH_PIVOT = Offset(247f, 355f)

    // ---- exact SVG paths from app_icon_thinking.svg ----
    val leftEye: Path = Path().apply {
        moveTo(74f, 308f)
        cubicTo(70f, 300f, 78f, 292f, 90f, 292f)
        lineTo(196f, 292f)
        cubicTo(208f, 292f, 216f, 300f, 212f, 310f)
        cubicTo(204f, 346f, 176f, 368f, 142f, 368f)
        cubicTo(110f, 368f, 82f, 342f, 74f, 308f)
        close()
    }

    /** Magnified right eye (enlarged & shifted inside the lens). */
    val rightEye: Path = Path().apply {
        moveTo(310f, 306f)
        cubicTo(306f, 296f, 314f, 288f, 328f, 288f)
        lineTo(442f, 288f)
        cubicTo(454f, 288f, 462f, 296f, 458f, 308f)
        cubicTo(450f, 348f, 420f, 374f, 384f, 374f)
        cubicTo(348f, 374f, 318f, 346f, 310f, 306f)
        close()
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(226f, 355f)
        cubicTo(228f, 372f + curveOffset, 266f, 372f + curveOffset, 268f, 355f)
    }

    /** Top curved lens reflection (lens-glare). */
    val glare: Path = Path().apply {
        moveTo(316f, 266f)
        cubicTo(340f, 230f, 408f, 220f, 454f, 252f)
        cubicTo(430f, 242f, 366f, 244f, 324f, 278f)
        close()
    }

    /** Character hand holding the handle — v2.4.4 base extended to y = 565 below the clip. */
    val hand: Path = Path().apply {
        moveTo(294f, 522f)
        cubicTo(292f, 480f, 304f, 440f, 336f, 432f)
        cubicTo(362f, 426f, 384f, 440f, 402f, 464f)
        cubicTo(420f, 486f, 434f, 504f, 444f, 522f)
        lineTo(456f, 565f)
        lineTo(276f, 565f)
        close()
    }

    /** Subtle warm rim highlight on the top edge of the hand (#785046, alpha 0.4, stroke 3.5). */
    val handHighlight: Path = Path().apply {
        moveTo(304f, 470f)
        cubicTo(312f, 444f, 332f, 434f, 356f, 434f)
        cubicTo(374f, 434f, 388f, 446f, 398f, 462f)
    }

    /** Moving lens clip: circle cx 386, cy 306, r 82. */
    val lensClip: Path = Path().apply { addOval(Rect(304f, 224f, 468f, 388f)) }

    // ---- exact SVG gradients (objectBoundingBox → 512 viewBox start/end) ----
    val eyeLeftBrush: Brush = Brush.verticalGradient(
        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2DADB)), startY = 292f, endY = 368f
    )
    val eyeBigBrush: Brush = Brush.verticalGradient(
        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2DADB)), startY = 288f, endY = 374f
    )
    val smileBrush: Brush = Brush.verticalGradient(
        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2DADB)), startY = 355f, endY = 368f
    )
    // rim-outer-grad: 0% #F2EAE4, 35% #B8A39A, 70% #8C756B, 100% #DFD2C9 (0,0 → 100%,100%).
    val rimOuterBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFF2EAE4), 0.35f to Color(0xFFB8A39A), 0.70f to Color(0xFF8C756B), 1f to Color(0xFFDFD2C9),
        start = Offset(300f, 220f), end = Offset(472f, 392f)
    )
    // rim-inner-grad: 0% #4A3A34, 50% #CBB9AE, 100% #6B564E (100%,0 → 0,100%).
    val rimInnerBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF4A3A34), 0.50f to Color(0xFFCBB9AE), 1f to Color(0xFF6B564E),
        start = Offset(465f, 227f), end = Offset(307f, 385f)
    )
    // Neck connector rectangles each map the gradients onto their own bounding box (SVG).
    val neckOuterBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFF2EAE4), 0.35f to Color(0xFFB8A39A), 0.70f to Color(0xFF8C756B), 1f to Color(0xFFDFD2C9),
        start = Offset(342f, 382f), end = Offset(366f, 414f)
    )
    val neckInnerBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF4A3A34), 0.50f to Color(0xFFCBB9AE), 1f to Color(0xFF6B564E),
        start = Offset(369f, 408f), end = Offset(339f, 416f)
    )
    // handle-grad: horizontal #3A2824 0% → #5E453E 50% → #241614 100%.
    val handleBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3A2824), 0.50f to Color(0xFF5E453E), 1f to Color(0xFF241614),
        start = Offset(340f, 476f), end = Offset(368f, 476f)
    )
    // hand-grad: diagonal #4A2D28 0% → #281210 45% → #170706 100% (original SVG hand bbox).
    val handBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF4A2D28), 0.45f to Color(0xFF281210), 1f to Color(0xFF170706),
        start = Offset(293.79f, 430.61f), end = Offset(444f, 522f)
    )
    // lens-tint: radialGradient cx 45% cy 35% r 65% of the lens circle bbox (304..468, 224..388).
    val lensTintBrush: Brush = Brush.radialGradient(
        0f to Color(0x38FFFFFF), 0.55f to Color(0x0FE6D8D3), 1f to Color(0x38210B0A),
        center = Offset(377.8f, 281.4f), radius = 106.6f
    )
    // lens-glare: vertical #FFFFFF alpha 0.55 → 0 over the glare path bbox (y 232.7..278).
    val glareBrush: Brush = Brush.verticalGradient(
        0f to Color(0x8CFFFFFF), 1f to Color(0x00FFFFFF),
        startY = 232.7f, endY = 278f
    )
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the anonymous / spy icon
 * (app_icon_anonymous.svg, v2.4.6): the rounded dark head silhouette, spy Fedora hat (crown,
 * dents, crease, ribbon, brim, rim highlight), small smile and Wayfarer spy sunglasses
 * (frame, rivets, clipped lenses, diagonal reflections). Built once; every SVG
 * `objectBoundingBox` gradient is mapped onto the element's own tight bounding box in viewBox
 * units (exactly what an SVG renderer does). The SVG drop-shadow filters (hat-shadow,
 * glasses-shadow) are not drawn — same flat rendering as the other marks.
 */
private object SpyArt {
    // ---- exact SVG paths from app_icon_anonymous.svg ----
    val head: Path = Path().apply {
        moveTo(-10f, 218f)
        cubicTo(35f, 170f, 125f, 148f, 256f, 148f)
        cubicTo(387f, 148f, 477f, 170f, 522f, 218f)
        lineTo(522f, 522f)
        lineTo(-10f, 522f)
        close()
    }

    val crown: Path = Path().apply {
        moveTo(116f, 175f)
        cubicTo(122f, 110f, 144f, 48f, 178f, 44f)
        cubicTo(202f, 42f, 232f, 62f, 256f, 62f)
        cubicTo(280f, 62f, 310f, 42f, 334f, 44f)
        cubicTo(368f, 48f, 390f, 110f, 396f, 175f)
        close()
    }

    val crease: Path = Path().apply {
        moveTo(192f, 52f)
        cubicTo(216f, 64f, 240f, 68f, 256f, 68f)
        cubicTo(272f, 68f, 296f, 64f, 320f, 52f)
    }

    val ribbon: Path = Path().apply {
        moveTo(118f, 144f)
        cubicTo(188f, 158f, 324f, 158f, 394f, 144f)
        lineTo(400f, 176f)
        cubicTo(326f, 190f, 186f, 190f, 112f, 176f)
        close()
    }

    val brim: Path = Path().apply {
        moveTo(32f, 162f)
        cubicTo(58f, 146f, 102f, 146f, 128f, 152f)
        cubicTo(188f, 168f, 324f, 168f, 384f, 152f)
        cubicTo(410f, 146f, 454f, 146f, 480f, 162f)
        cubicTo(492f, 170f, 488f, 188f, 466f, 202f)
        cubicTo(412f, 232f, 320f, 242f, 256f, 242f)
        cubicTo(192f, 242f, 100f, 232f, 46f, 202f)
        cubicTo(24f, 188f, 20f, 170f, 32f, 162f)
        close()
    }

    val brimRim: Path = Path().apply {
        moveTo(34f, 176f)
        cubicTo(90f, 218f, 188f, 232f, 256f, 232f)
        cubicTo(324f, 232f, 422f, 218f, 478f, 176f)
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(232f, 356f)
        cubicTo(236f, 376f + curveOffset, 276f, 376f + curveOffset, 280f, 356f)
    }

    val frame: Path = Path().apply {
        moveTo(52f, 266f)
        cubicTo(52f, 254f, 70f, 248f, 150f, 248f)
        cubicTo(210f, 248f, 232f, 254f, 240f, 264f)
        cubicTo(246f, 262f, 266f, 262f, 272f, 264f)
        cubicTo(280f, 254f, 302f, 248f, 362f, 248f)
        cubicTo(442f, 248f, 460f, 254f, 460f, 266f)
        cubicTo(460f, 278f, 452f, 284f, 444f, 288f)
        cubicTo(442f, 340f, 416f, 382f, 364f, 382f)
        cubicTo(308f, 382f, 282f, 344f, 274f, 298f)
        cubicTo(272f, 286f, 266f, 280f, 256f, 280f)
        cubicTo(246f, 280f, 240f, 286f, 238f, 298f)
        cubicTo(230f, 344f, 204f, 382f, 148f, 382f)
        cubicTo(96f, 382f, 70f, 340f, 68f, 288f)
        cubicTo(60f, 284f, 52f, 278f, 52f, 266f)
        close()
    }

    val leftLens: Path = Path().apply {
        moveTo(86f, 286f)
        cubicTo(84f, 268f, 102f, 258f, 152f, 258f)
        cubicTo(206f, 258f, 226f, 266f, 224f, 288f)
        cubicTo(221f, 334f, 198f, 370f, 148f, 370f)
        cubicTo(102f, 370f, 88f, 334f, 86f, 286f)
        close()
    }

    val rightLens: Path = Path().apply {
        moveTo(426f, 286f)
        cubicTo(428f, 268f, 410f, 258f, 360f, 258f)
        cubicTo(306f, 258f, 286f, 266f, 288f, 288f)
        cubicTo(291f, 334f, 314f, 370f, 364f, 370f)
        cubicTo(410f, 370f, 424f, 334f, 426f, 286f)
        close()
    }

    /** SVG `left-lens-clip` / `right-lens-clip` — the exact lens outlines. */
    val leftLensClip: Path get() = leftLens
    val rightLensClip: Path get() = rightLens

    // ---- diagonal lens reflection polygons (clipped inside each lens) ----
    val leftShine1: Path = Path().apply {
        moveTo(108f, 248f); lineTo(148f, 248f); lineTo(92f, 380f); lineTo(52f, 380f); close()
    }
    val leftShine2: Path = Path().apply {
        moveTo(160f, 248f); lineTo(178f, 248f); lineTo(122f, 380f); lineTo(104f, 380f); close()
    }
    val rightShine1: Path = Path().apply {
        moveTo(308f, 248f); lineTo(348f, 248f); lineTo(292f, 380f); lineTo(252f, 380f); close()
    }
    val rightShine2: Path = Path().apply {
        moveTo(360f, 248f); lineTo(378f, 248f); lineTo(322f, 380f); lineTo(304f, 380f); close()
    }

    // ---- exact SVG gradients (objectBoundingBox → 512 viewBox start/end) ----
    // head-grad: vertical #120605 0% → #1E0807 48% → #3B0D0B 85% → #4A110E 100% (bbox y 148..522).
    val headBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF120605), 0.48f to Color(0xFF1E0807), 0.85f to Color(0xFF3B0D0B), 1f to Color(0xFF4A110E),
        startY = 148f, endY = 522f
    )
    // hat-crown-grad: vertical #4A4140 0% → #2E2625 30% → #1A1414 100% (bbox y 43.9..175).
    val crownBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF4A4140), 0.30f to Color(0xFF2E2625), 1f to Color(0xFF1A1414),
        startY = 43.9f, endY = 175f
    )
    // hat-band-grad: horizontal #181212 0% → #261E1E 50% → #140F0F 100% (bbox x 112..400).
    val ribbonBrush: Brush = Brush.horizontalGradient(
        0f to Color(0xFF181212), 0.50f to Color(0xFF261E1E), 1f to Color(0xFF140F0F),
        startX = 112f, endX = 400f
    )
    // hat-brim-grad: vertical #382F2E 0% → #1F1818 55% → #120C0C 100% (bbox y 148.3..242).
    val brimBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF382F2E), 0.55f to Color(0xFF1F1818), 1f to Color(0xFF120C0C),
        startY = 148.3f, endY = 242f
    )
    // dent-grad: radialGradient cx 50% cy 40% r 55% of the ellipse bbox (148..216, 64..152) —
    // #110B0B alpha 0.9 → #2B2221 alpha 0. Drawn through a 44/34 vertical scale (see drawSpyMark).
    val dentBrush: Brush = Brush.radialGradient(
        0f to Color(0xE6110B0B), 1f to Color(0x002B2221),
        center = Offset(182f, 101.2f), radius = 37.4f
    )
    // frame-grad: vertical #4F4948 0% → #262120 45% → #151111 100% (bbox y 248..382).
    val frameBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF4F4948), 0.45f to Color(0xFF262120), 1f to Color(0xFF151111),
        startY = 248f, endY = 382f
    )
    // lens-grad: diagonal #2E2827 0% → #1B1515 50% → #0E0A0A 100% (0,0 → 100%,100% of each lens bbox).
    val leftLensBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF2E2827), 0.50f to Color(0xFF1B1515), 1f to Color(0xFF0E0A0A),
        start = Offset(85.85f, 258f), end = Offset(224.13f, 370f)
    )
    val rightLensBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF2E2827), 0.50f to Color(0xFF1B1515), 1f to Color(0xFF0E0A0A),
        start = Offset(287.87f, 258f), end = Offset(426.15f, 370f)
    )
    // smile-grad: vertical #FFFFFF → #DFD7D8 over the smile path bbox (y 356..371).
    val smileBrush: Brush = Brush.verticalGradient(
        listOf(Color(0xFFFFFFFF), Color(0xFFDFD7D8)), startY = 356f, endY = 371f
    )
    // shine-grad: diagonal #FFFFFF alpha 0.28 → 0.06 per reflection polygon bbox.
    val leftShineBrush1: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 1f to Color(0x0FFFFFFF), start = Offset(52f, 248f), end = Offset(148f, 380f)
    )
    val leftShineBrush2: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 1f to Color(0x0FFFFFFF), start = Offset(104f, 248f), end = Offset(178f, 380f)
    )
    val rightShineBrush1: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 1f to Color(0x0FFFFFFF), start = Offset(252f, 248f), end = Offset(348f, 380f)
    )
    val rightShineBrush2: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 1f to Color(0x0FFFFFFF), start = Offset(304f, 248f), end = Offset(378f, 380f)
    )
    /** Cool white-blue of the sweeping lens glint (drawn at [SpyFrame.glintAlpha]). */
    val glintColor: Color = Color(0xFFDDEEFF)
}

/**
 * v2.5.4 — file-review layers of app_icon_files.svg (round opaque smokey glasses + 6 floating
 * files / folders / chart cards), drawn in 512×512 viewBox units and faded by [alpha]
 * (= filesBlend × (1 − anonBlend)).
 *
 * The outer rounded-square Canvas, coral background and dark head silhouette NEVER move. The
 * back layer ([drawFilesBack]) draws the two orbit arcs and the four upper floating items
 * BEFORE the head silhouette (exactly like the SVG, so the head overlaps their edges); the
 * front layer ([drawFilesFront]) draws the small breath-smile, the opaque glasses (with the
 * sweeping diagonal glare streaks clipped inside both r = 64 lens circles) and the lower two
 * floating items AFTER the head. Every floating item translates by its own [FilesFrame.itemTx]
 * / [FilesFrame.itemTy] and tilts by [FilesFrame.itemRot] around its own local origin, on top of
 * the exact SVG `translate(x, y) rotate(deg)` of the source artwork.
 */
private fun DrawScope.drawFilesBack(g: FilesFrame, alpha: Float) {
    // Subtle orbit arcs behind the upper files — opacity gently pulses 0.26..0.46.
    val orbit = g.orbitAlpha * alpha
    withTransform({
        translate(left = FilesArt.ARC1_CX, top = FilesArt.ARC1_CY)
        rotate(degrees = FilesArt.ARC1_ROT, pivot = Offset.Zero)
    }) {
        drawPath(
            path = FilesArt.arcOuter, color = Color(0xFFFFE0C8), alpha = orbit,
            style = Stroke(width = 2.5f, cap = StrokeCap.Round)
        )
    }
    withTransform({
        translate(left = FilesArt.ARC2_CX, top = FilesArt.ARC2_CY)
        rotate(degrees = FilesArt.ARC2_ROT, pivot = Offset.Zero)
    }) {
        drawPath(
            path = FilesArt.arcInner, color = Color(0xFFFFE0C8), alpha = orbit,
            style = Stroke(width = 2f, cap = StrokeCap.Round)
        )
    }
    // Top 4 floating items (behind the head silhouette).
    drawFloatingItem(0, g, alpha)
    drawFloatingItem(1, g, alpha)
    drawFloatingItem(2, g, alpha)
    drawFloatingItem(3, g, alpha)
}

private fun DrawScope.drawFilesFront(g: FilesFrame, alpha: Float) {
    // Small original white smile (#FFFFFF → #E2DADB, stroke 17 round cap) — breathes gently.
    drawPath(
        path = FilesArt.smilePath(g.smileCurve), brush = FilesArt.smileBrush, alpha = alpha,
        style = Stroke(width = 17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    // Round opaque smokey glasses — subtle scanning tilt/bob and tiny peek inside the head.
    withTransform({
        translate(left = g.glassesTx, top = g.glassesTy)
        rotate(
            degrees = g.glassesRot,
            pivot = Offset(FilesArt.GLASSES_PIVOT_X, FilesArt.GLASSES_PIVOT_Y)
        )
    }) {
        // Left & right temple arms.
        drawPath(
            path = FilesArt.armLeft, brush = FilesArt.frameArmBrush, alpha = alpha,
            style = Stroke(width = 13f, cap = StrokeCap.Round)
        )
        drawPath(
            path = FilesArt.armRight, brush = FilesArt.frameArmBrush, alpha = alpha,
            style = Stroke(width = 13f, cap = StrokeCap.Round)
        )
        // Center bridge.
        drawPath(
            path = FilesArt.bridge, brush = FilesArt.frameBridgeBrush, alpha = alpha,
            style = Stroke(width = 14f, cap = StrokeCap.Round)
        )
        // Left opaque dark lens + clipped diagonal glares + sweeping glare streak + rims.
        drawCircle(brush = FilesArt.lensLeftBrush, radius = 64f, center = Offset(154f, 316f), alpha = alpha)
        clipPath(FilesArt.leftLensClip) {
            drawPath(path = FilesArt.glareL1, brush = FilesArt.glareBrushL1, alpha = alpha)
            drawPath(path = FilesArt.glareL2, brush = FilesArt.glareBrushL2, alpha = alpha)
            if (g.glareAlpha > 0f) {
                withTransform({ translate(left = g.glareTx, top = 0f) }) {
                    drawPath(path = FilesArt.streakLeft, color = Color.White, alpha = g.glareAlpha * alpha)
                }
            }
        }
        drawCircle(
            brush = FilesArt.rimLeftBrush, radius = 66f, center = Offset(154f, 316f),
            style = Stroke(width = 14f), alpha = alpha
        )
        drawCircle(
            color = Color(0xFF6E6665), radius = 59f, center = Offset(154f, 316f),
            style = Stroke(width = 1.8f), alpha = 0.4f * alpha
        )
        // Right opaque dark lens + clipped diagonal glares + sweeping glare streak + rims.
        drawCircle(brush = FilesArt.lensRightBrush, radius = 64f, center = Offset(358f, 316f), alpha = alpha)
        clipPath(FilesArt.rightLensClip) {
            drawPath(path = FilesArt.glareR1, brush = FilesArt.glareBrushR1, alpha = alpha)
            drawPath(path = FilesArt.glareR2, brush = FilesArt.glareBrushR2, alpha = alpha)
            if (g.glareAlpha > 0f) {
                withTransform({ translate(left = g.glareTx, top = 0f) }) {
                    drawPath(path = FilesArt.streakRight, color = Color.White, alpha = g.glareAlpha * alpha)
                }
            }
        }
        drawCircle(
            brush = FilesArt.rimRightBrush, radius = 66f, center = Offset(358f, 316f),
            style = Stroke(width = 14f), alpha = alpha
        )
        drawCircle(
            color = Color(0xFF6E6665), radius = 59f, center = Offset(358f, 316f),
            style = Stroke(width = 1.8f), alpha = 0.4f * alpha
        )
    }
    // Lower-left document sheet and lower-right glowing pie-chart card (in front of head).
    drawFloatingItem(4, g, alpha)
    drawFloatingItem(5, g, alpha)
}

/** Draws one of the 6 floating items with its base SVG transform + bob / drift / tilt motion. */
private fun DrawScope.drawFloatingItem(index: Int, g: FilesFrame, alpha: Float) {
    val dx = g.itemTx.getOrElse(index) { 0f }
    val dy = g.itemTy.getOrElse(index) { 0f }
    val drot = g.itemRot.getOrElse(index) { 0f }
    withTransform({
        translate(left = FilesArt.ITEM_X[index] + dx, top = FilesArt.ITEM_Y[index] + dy)
        rotate(degrees = FilesArt.ITEM_ROT[index] + drot, pivot = Offset.Zero)
    }) {
        when (index) {
            0 -> {
                // Top-left peach folder (translate(36, 98) rotate(-14)).
                drawPath(path = FilesArt.folderPeachBack, color = Color(0xFFF2AA6A), alpha = alpha)
                drawRoundRect(
                    color = Color.White, topLeft = Offset(7f, 10f), size = Size(54f, 16f),
                    cornerRadius = CornerRadius(2.5f), alpha = alpha
                )
                drawRoundRect(
                    brush = FilesArt.folderPeachBrush, topLeft = Offset(0f, 17f), size = Size(70f, 37f),
                    cornerRadius = CornerRadius(7f), alpha = alpha
                )
            }
            1 -> {
                // Upper-left glowing line-chart card (translate(104, 34) rotate(-8)).
                drawChartGlow(g, 42f, 27f, alpha)
                drawRoundRect(
                    brush = FilesArt.cardGlowBrush, topLeft = Offset(0f, 0f), size = Size(84f, 54f),
                    cornerRadius = CornerRadius(10f), alpha = alpha
                )
                drawPath(
                    path = FilesArt.lineChartPolyline, color = Color(0xFFF0A54B), alpha = alpha,
                    style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawCircle(color = Color(0xFFF0A54B), radius = 5f, center = Offset(16f, 38f), alpha = alpha)
                drawCircle(color = Color(0xFFF0A54B), radius = 5f, center = Offset(68f, 14f), alpha = alpha)
            }
            2 -> {
                // Top-right document sheet (translate(358, 30) rotate(12)).
                drawPath(path = FilesArt.docTopSheet, brush = FilesArt.docTopBrush, alpha = alpha)
                drawPath(path = FilesArt.docTopFold, color = Color(0xFFF3B9A6), alpha = alpha)
                drawRoundRect(
                    color = Color(0xFFE39784), topLeft = Offset(12f, 26f), size = Size(32f, 6f),
                    cornerRadius = CornerRadius(3f), alpha = alpha
                )
                drawRoundRect(
                    color = Color(0xFFE39784), topLeft = Offset(12f, 39f), size = Size(46f, 6f),
                    cornerRadius = CornerRadius(3f), alpha = alpha
                )
                drawRoundRect(
                    color = Color(0xFFE39784), topLeft = Offset(12f, 52f), size = Size(40f, 6f),
                    cornerRadius = CornerRadius(3f), alpha = alpha
                )
                drawRoundRect(
                    color = Color(0xFFE39784), topLeft = Offset(12f, 65f), size = Size(36f, 6f),
                    cornerRadius = CornerRadius(3f), alpha = alpha
                )
            }
            3 -> {
                // Mid-right coral folder (translate(402, 108) rotate(10)).
                drawPath(path = FilesArt.folderCoralBack, color = Color(0xFFEC6D52), alpha = alpha)
                drawRoundRect(
                    color = Color.White, topLeft = Offset(8f, 10f), size = Size(58f, 17f),
                    cornerRadius = CornerRadius(2.5f), alpha = alpha
                )
                drawRoundRect(
                    brush = FilesArt.folderCoralBrush, topLeft = Offset(0f, 17f), size = Size(76f, 39f),
                    cornerRadius = CornerRadius(7f), alpha = alpha
                )
            }
            4 -> {
                // Lower-left document sheet (translate(20, 412) rotate(-16)).
                drawPath(path = FilesArt.docLowSheet, brush = FilesArt.docLowBrush, alpha = alpha)
                drawPath(path = FilesArt.docLowFold, color = Color(0xFFF3B9A6), alpha = alpha)
                drawRoundRect(
                    color = Color(0xFFE39784), topLeft = Offset(10f, 24f), size = Size(30f, 5f),
                    cornerRadius = CornerRadius(2.5f), alpha = alpha
                )
                drawRoundRect(
                    color = Color(0xFFE39784), topLeft = Offset(10f, 36f), size = Size(42f, 5f),
                    cornerRadius = CornerRadius(2.5f), alpha = alpha
                )
                drawRoundRect(
                    color = Color(0xFFE39784), topLeft = Offset(10f, 48f), size = Size(36f, 5f),
                    cornerRadius = CornerRadius(2.5f), alpha = alpha
                )
            }
            else -> {
                // Lower-right glowing pie-chart card (translate(396, 416) rotate(12)).
                drawChartGlow(g, 42f, 26f, alpha)
                drawRoundRect(
                    brush = FilesArt.cardGlowPieBrush, topLeft = Offset(0f, 0f), size = Size(84f, 52f),
                    cornerRadius = CornerRadius(10f), alpha = alpha
                )
                drawCircle(color = Color(0xFFF0B17A), radius = 13f, center = Offset(24f, 26f), alpha = alpha)
                drawPath(path = FilesArt.pieWedge, color = Color(0xFFFFF7EC), alpha = alpha)
                drawRoundRect(
                    color = Color(0xFFE3AE88), topLeft = Offset(44f, 18f), size = Size(26f, 5f),
                    cornerRadius = CornerRadius(2.5f), alpha = alpha
                )
                drawRoundRect(
                    color = Color(0xFFE3AE88), topLeft = Offset(44f, 29f), size = Size(20f, 5f),
                    cornerRadius = CornerRadius(2.5f), alpha = alpha
                )
            }
        }
    }
}

/** Breathing warm glow behind the two glowing chart cards (pulses with [FilesFrame.glowPulse]). */
private fun DrawScope.drawChartGlow(g: FilesFrame, cx: Float, cy: Float, alpha: Float) {
    val pulse = g.glowPulse.coerceIn(0f, 1f)
    val glowAlpha = (0.30f + 0.35f * pulse) * alpha
    val radius = 66f + 8f * pulse
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFFE3B8), Color(0x00FFE3B8)),
            center = Offset(cx, cy),
            radius = radius
        ),
        topLeft = Offset(cx - radius * 1.25f, cy - radius * 0.95f),
        size = Size(radius * 2.5f, radius * 1.9f),
        alpha = glowAlpha
    )
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the file-review icon
 * (app_icon_files.svg, v2.5.4): orbit arcs, the 6 floating files / folders / chart cards,
 * the smile and the round opaque smokey glasses with their clipped diagonal glares. Built
 * once; every SVG `objectBoundingBox` gradient is mapped onto the element's own tight bounding
 * box in the element's local (pre-transform) coordinates, exactly like an SVG renderer.
 */
private object FilesArt {
    // ---- orbit arcs: M 30 165 A 225 110 -5 0 1 482 185 / M 65 130 A 190 90 -7 0 1 445 148 ----
    // Endpoint→centre conversion of the two SVG arcs: centre, radii, rotation and the 180° sweep.
    const val ARC1_CX = 256f
    const val ARC1_CY = 175f
    const val ARC1_ROT = -5f
    const val ARC1_START = -164.863f
    const val ARC1_SWEEP = 180f
    const val ARC2_CX = 255f
    const val ARC2_CY = 139f
    const val ARC2_ROT = -7f
    const val ARC2_START = -160.135f
    const val ARC2_SWEEP = 180f

    val arcOuter: Path = Path().apply {
        arcTo(Rect(-232.3f, -113.6f, 232.3f, 113.6f), ARC1_START, ARC1_SWEEP, true)
    }
    val arcInner: Path = Path().apply {
        arcTo(Rect(-199.3f, -94.4f, 199.3f, 94.4f), ARC2_START, ARC2_SWEEP, true)
    }

    // ---- base transforms of the 6 floating items (exact SVG translate + rotate) ----
    val ITEM_X = floatArrayOf(36f, 104f, 358f, 402f, 20f, 396f)
    val ITEM_Y = floatArrayOf(98f, 34f, 30f, 108f, 412f, 416f)
    val ITEM_ROT = floatArrayOf(-14f, -8f, 12f, 10f, -16f, 12f)

    // ---- exact SVG paths ----
    val folderPeachBack: Path = Path().apply {
        moveTo(0f, 10f)
        cubicTo(0f, 5f, 4f, 2f, 9f, 2f)
        lineTo(26f, 2f)
        cubicTo(30f, 2f, 33f, 5f, 36f, 8f)
        lineTo(62f, 8f)
        cubicTo(67f, 8f, 70f, 11f, 70f, 16f)
        lineTo(70f, 46f)
        cubicTo(70f, 51f, 66f, 54f, 61f, 54f)
        lineTo(9f, 54f)
        cubicTo(4f, 54f, 0f, 50f, 0f, 45f)
        close()
    }

    val folderCoralBack: Path = Path().apply {
        moveTo(0f, 10f)
        cubicTo(0f, 5f, 4f, 2f, 9f, 2f)
        lineTo(26f, 2f)
        cubicTo(30f, 2f, 33f, 5f, 36f, 8f)
        lineTo(68f, 8f)
        cubicTo(73f, 8f, 76f, 11f, 76f, 16f)
        lineTo(76f, 48f)
        cubicTo(76f, 53f, 72f, 56f, 67f, 56f)
        lineTo(9f, 56f)
        cubicTo(4f, 56f, 0f, 52f, 0f, 47f)
        close()
    }

    val lineChartPolyline: Path = Path().apply {
        moveTo(16f, 38f)
        lineTo(34f, 26f)
        lineTo(52f, 32f)
        lineTo(68f, 14f)
    }

    val docTopSheet: Path = Path().apply {
        moveTo(0f, 8f)
        cubicTo(0f, 3f, 3f, 0f, 8f, 0f)
        lineTo(50f, 0f)
        lineTo(72f, 20f)
        lineTo(72f, 86f)
        cubicTo(72f, 91f, 68f, 94f, 63f, 94f)
        lineTo(8f, 94f)
        cubicTo(3f, 94f, 0f, 91f, 0f, 86f)
        close()
    }

    val docTopFold: Path = Path().apply {
        moveTo(50f, 0f)
        lineTo(50f, 15f)
        cubicTo(50f, 18f, 52f, 20f, 55f, 20f)
        lineTo(72f, 20f)
        close()
    }

    val docLowSheet: Path = Path().apply {
        moveTo(0f, 8f)
        cubicTo(0f, 3f, 3f, 0f, 8f, 0f)
        lineTo(46f, 0f)
        lineTo(66f, 18f)
        lineTo(66f, 76f)
        cubicTo(66f, 81f, 62f, 84f, 57f, 84f)
        lineTo(8f, 84f)
        cubicTo(3f, 84f, 0f, 81f, 0f, 76f)
        close()
    }

    val docLowFold: Path = Path().apply {
        moveTo(46f, 0f)
        lineTo(46f, 14f)
        cubicTo(46f, 16f, 48f, 18f, 50f, 18f)
        lineTo(66f, 18f)
        close()
    }

    /** Pie wedge: M 24 26 L 24 13 A 13 13 0 0 1 36 21 Z (r 13 around (24, 26), −90° → −22.62°). */
    val pieWedge: Path = Path().apply {
        moveTo(24f, 13f)
        arcTo(Rect(11f, 13f, 37f, 39f), -90f, 67.38f, false)
        lineTo(24f, 26f)
        close()
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(234f, 366f)
        cubicTo(238f, 384f + curveOffset, 274f, 384f + curveOffset, 278f, 366f)
    }

    // ---- glasses (round opaque smokey) ----
    const val GLASSES_PIVOT_X = 256f
    const val GLASSES_PIVOT_Y = 316f

    val armLeft: Path = Path().apply { moveTo(52f, 296f); lineTo(90f, 306f) }
    val armRight: Path = Path().apply { moveTo(460f, 296f); lineTo(422f, 306f) }
    val bridge: Path = Path().apply {
        moveTo(222f, 308f)
        cubicTo(236f, 292f, 276f, 292f, 290f, 308f)
    }

    /** SVG `left-lens-clip` / `right-lens-clip` — circles r 64 at (154, 316) and (358, 316). */
    val leftLensClip: Path = Path().apply { addOval(Rect(90f, 252f, 218f, 380f)) }
    val rightLensClip: Path = Path().apply { addOval(Rect(294f, 252f, 422f, 380f)) }

    val glareL1: Path = Path().apply {
        moveTo(90f, 240f); lineTo(142f, 240f); lineTo(76f, 392f); lineTo(24f, 392f); close()
    }
    val glareL2: Path = Path().apply {
        moveTo(158f, 240f); lineTo(178f, 240f); lineTo(112f, 392f); lineTo(92f, 392f); close()
    }
    val glareR1: Path = Path().apply {
        moveTo(294f, 240f); lineTo(346f, 240f); lineTo(280f, 392f); lineTo(228f, 392f); close()
    }
    val glareR2: Path = Path().apply {
        moveTo(362f, 240f); lineTo(382f, 240f); lineTo(316f, 392f); lineTo(296f, 392f); close()
    }

    /** Diagonal glare streak band drawn inside each lens and swept by [FilesFrame.glareTx]. */
    val streakLeft: Path = Path().apply {
        moveTo(140f, 244f); lineTo(168f, 244f); lineTo(102f, 388f); lineTo(74f, 388f); close()
    }
    val streakRight: Path = Path().apply {
        moveTo(344f, 244f); lineTo(372f, 244f); lineTo(306f, 388f); lineTo(278f, 388f); close()
    }

    // ---- exact SVG gradients (objectBoundingBox → local coordinates) ----
    val folderPeachBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFE0AC), 1f to Color(0xFFF7BC7D), startY = 17f, endY = 54f
    )
    val folderCoralBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFA58C), 1f to Color(0xFFF47A5E), startY = 17f, endY = 56f
    )
    val cardGlowBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFFFF7EC), 1f to Color(0xFFFFE6CE), start = Offset(0f, 0f), end = Offset(84f, 54f)
    )
    val cardGlowPieBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFFFF7EC), 1f to Color(0xFFFFE6CE), start = Offset(0f, 0f), end = Offset(84f, 52f)
    )
    val docTopBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFFFF3EE), 1f to Color(0xFFFFD4C6), start = Offset(0f, 0f), end = Offset(72f, 94f)
    )
    val docLowBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFFFF3EE), 1f to Color(0xFFFFD4C6), start = Offset(0f, 0f), end = Offset(66f, 84f)
    )
    val smileBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 366f, endY = 384f
    )
    // frame-smokey: vertical #4A4443 0% → #2A2524 35% → #1C1817 75% → #36302F 100%.
    val frameArmBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF4A4443), 0.35f to Color(0xFF2A2524), 0.75f to Color(0xFF1C1817), 1f to Color(0xFF36302F),
        startY = 296f, endY = 306f
    )
    val frameBridgeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF4A4443), 0.35f to Color(0xFF2A2524), 0.75f to Color(0xFF1C1817), 1f to Color(0xFF36302F),
        startY = 292f, endY = 308f
    )
    // lens-opaque: diagonal #3A3433 0% → #1F1A19 40% → #0D0909 100% per lens bbox.
    val lensLeftBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3A3433), 0.40f to Color(0xFF1F1A19), 1f to Color(0xFF0D0909),
        start = Offset(90f, 252f), end = Offset(218f, 380f)
    )
    val lensRightBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3A3433), 0.40f to Color(0xFF1F1A19), 1f to Color(0xFF0D0909),
        start = Offset(294f, 252f), end = Offset(422f, 380f)
    )
    // rim stroke gradients: frame-smokey over each r 66 circle bbox (y 250..382).
    val rimLeftBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF4A4443), 0.35f to Color(0xFF2A2524), 0.75f to Color(0xFF1C1817), 1f to Color(0xFF36302F),
        startY = 250f, endY = 382f
    )
    val rimRightBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF4A4443), 0.35f to Color(0xFF2A2524), 0.75f to Color(0xFF1C1817), 1f to Color(0xFF36302F),
        startY = 250f, endY = 382f
    )
    // lens-glare: diagonal #FFFFFF 0.28 → 0.06 → 0 per glare polygon bbox.
    val glareBrushL1: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 0.50f to Color(0x0FFFFFFF), 1f to Color(0x00FFFFFF),
        start = Offset(24f, 240f), end = Offset(142f, 392f)
    )
    val glareBrushL2: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 0.50f to Color(0x0FFFFFFF), 1f to Color(0x00FFFFFF),
        start = Offset(92f, 240f), end = Offset(178f, 392f)
    )
    val glareBrushR1: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 0.50f to Color(0x0FFFFFFF), 1f to Color(0x00FFFFFF),
        start = Offset(228f, 240f), end = Offset(346f, 392f)
    )
    val glareBrushR2: Brush = Brush.linearGradient(
        0f to Color(0x47FFFFFF), 0.50f to Color(0x0FFFFFFF), 1f to Color(0x00FFFFFF),
        start = Offset(296f, 240f), end = Offset(382f, 392f)
    )
}

/**
 * v2.5.5 — painter layers of app_icon_painter.svg, drawn in 512×512 viewBox units and faded by
 * [alpha] (= painterBlend × (1 − anonBlend)).
 *
 * The outer rounded-square Canvas, coral background and dark head silhouette NEVER move. On top
 * of the head silhouette it draws, in exact SVG z-order: the tilted painter beret (gentle bob /
 * tilt), the happy painting eyes & smile (joyful bounce / squish + warm smile pulse), the small
 * cheek paint smudge, the paint cup with its shimmering coral liquid, the wooden palette with 5
 * paint dots (slight sway / tilt), the wooden easel & raw canvas back (stretcher bars, bevel,
 * cross bar, legs, spine, brace, skewed shelf) and finally the hand + paintbrush as ONE rigid
 * group that sweeps / dabs toward the canvas and tilts up to ±9° around the brush grip.
 */
private fun DrawScope.drawPainterMark(p: PainterFrame, alpha: Float) {
    // 1) Tilted painter beret (base translate(116,118) rotate(-22)) — gentle bob / tilt.
    withTransform({
        translate(left = PainterArt.BERET_X + p.beretTx, top = PainterArt.BERET_Y + p.beretTy)
        rotate(degrees = -22f + p.beretRot, pivot = Offset.Zero)
    }) {
        drawOval(
            brush = PainterArt.beretBrush, topLeft = Offset(-86f, -38f), size = Size(172f, 76f),
            alpha = alpha
        )
        drawPath(
            path = PainterArt.beretHighlight, color = Color(0xFF6B6060), alpha = 0.45f * alpha,
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )
        drawPath(
            path = PainterArt.beretStem, color = Color(0xFF2B2424), alpha = alpha,
            style = Stroke(width = 9f, cap = StrokeCap.Round)
        )
        drawPath(
            path = PainterArt.beretBrim, color = Color(0xFF120D0D), alpha = alpha,
            style = Stroke(width = 8f, cap = StrokeCap.Round)
        )
    }
    // 2) Happy painting eyes & smile — joyful little bounce / squish + warm smile pulse.
    withTransform({ translate(left = 0f, top = p.faceTy) }) {
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = PainterArt.LEFT_EYE_PIVOT) }) {
            drawPath(path = PainterArt.leftEye, brush = PainterArt.leftEyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = PainterArt.RIGHT_EYE_PIVOT) }) {
            drawPath(path = PainterArt.rightEye, brush = PainterArt.rightEyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = p.smileScaleX, scaleY = 1f, pivot = PainterArt.MOUTH_PIVOT) }) {
            drawPath(
                path = PainterArt.smilePath(p.smileCurve), brush = PainterArt.smileBrush, alpha = alpha,
                style = Stroke(width = 15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
    // 3) Small paint smudge on the cheek (translate(114,308) rotate(12)).
    withTransform({
        translate(left = 114f, top = 308f)
        rotate(degrees = 12f, pivot = Offset.Zero)
    }) {
        drawOval(color = Color(0xFFFF73A1), topLeft = Offset(-14f, -8f), size = Size(28f, 16f), alpha = alpha)
        drawCircle(color = Color(0xFFFFD166), radius = 5f, center = Offset(-14f, -4f), alpha = alpha)
        drawCircle(color = Color(0xFFFFD166), radius = 4f, center = Offset(16f, 8f), alpha = alpha)
    }
    // 4) Paint cup at bottom center-left (translate(186,464)) — subtle warm liquid shimmer.
    val shimmer = p.cupShimmer.coerceIn(0f, 1f)
    withTransform({ translate(left = PainterArt.CUP_X, top = PainterArt.CUP_Y) }) {
        drawPath(path = PainterArt.cupBody, color = Color(0xFFC98D5B), alpha = alpha)
        drawOval(color = Color(0xFF8C532A), topLeft = Offset(-26f, -9f), size = Size(52f, 18f), alpha = alpha)
        drawOval(color = Color(0xFFFF6D4D), topLeft = Offset(-21f, -4f), size = Size(42f, 12f), alpha = alpha)
        val glossX = (shimmer - 0.5f) * 12f
        drawOval(
            color = Color(0xFFFFE0C8), topLeft = Offset(glossX - 12f, -2.2f), size = Size(24f, 5f),
            alpha = (0.08f + 0.34f * shimmer) * alpha
        )
        drawPath(path = PainterArt.cupDrip, color = Color(0xFFFF9F68), alpha = alpha)
    }
    // 5) Wooden palette (base translate(432,396) rotate(-14)) — slight sway / tilt.
    withTransform({
        translate(left = PainterArt.PALETTE_X + p.paletteTx, top = PainterArt.PALETTE_Y + p.paletteTy)
        rotate(degrees = -14f + p.paletteRot, pivot = Offset.Zero)
    }) {
        drawPath(path = PainterArt.palette, brush = PainterArt.paletteBrush, alpha = alpha)
        drawOval(color = Color(0xFF1E0807), topLeft = Offset(-37f, -22f), size = Size(22f, 16f), alpha = alpha)
        drawCircle(color = Color(0xFFFF6D4D), radius = 10f, center = Offset(6f, -32f), alpha = alpha)
        drawCircle(color = Color(0xFFC77DFF), radius = 10f, center = Offset(40f, -26f), alpha = alpha)
        drawCircle(color = Color(0xFF4CC9F0), radius = 10f, center = Offset(52f, 4f), alpha = alpha)
        drawCircle(color = Color(0xFFFFD166), radius = 10f, center = Offset(32f, 32f), alpha = alpha)
        drawCircle(color = Color(0xFFFFFFFF), radius = 9f, center = Offset(2f, 34f), alpha = alpha)
    }
    // 6) Wooden easel & raw canvas back (canvas translate(296,306) skewY(-8), legs rotated ±14°).
    withTransform({
        translate(left = 296f, top = 306f)
        transform(PainterArt.skewCanvas)
    }) {
        drawRoundRect(
            brush = PainterArt.canvasBackBrush, topLeft = Offset.Zero, size = Size(144f, 150f),
            cornerRadius = CornerRadius(5f), alpha = alpha
        )
        drawRoundRect(
            brush = PainterArt.stretcherOuterBrush, topLeft = Offset.Zero, size = Size(144f, 150f),
            cornerRadius = CornerRadius(5f), alpha = alpha, style = Stroke(width = 18f)
        )
        drawRoundRect(
            color = Color(0xFF9D7246), topLeft = Offset(9f, 9f), size = Size(126f, 132f),
            cornerRadius = CornerRadius(0f), alpha = 0.55f * alpha, style = Stroke(width = 2f)
        )
        drawRect(
            brush = PainterArt.stretcherCrossBrush, topLeft = Offset(9f, 68f),
            size = Size(126f, 14f), alpha = alpha
        )
    }
    withTransform({ rotate(degrees = 14f, pivot = Offset(324f, 400f)) }) {
        drawRoundRect(
            brush = PainterArt.legLeftBrush, topLeft = Offset(316f, 290f), size = Size(16f, 232f),
            cornerRadius = CornerRadius(4f), alpha = alpha
        )
    }
    withTransform({ rotate(degrees = -14f, pivot = Offset(414f, 400f)) }) {
        drawRoundRect(
            brush = PainterArt.legRightBrush, topLeft = Offset(406f, 290f), size = Size(16f, 232f),
            cornerRadius = CornerRadius(4f), alpha = alpha
        )
    }
    drawRoundRect(
        color = Color(0xFFA86839), topLeft = Offset(366f, 266f), size = Size(16f, 252f),
        cornerRadius = CornerRadius(4f), alpha = alpha
    )
    drawRoundRect(
        color = Color(0xFF8C532A), topLeft = Offset(330f, 346f), size = Size(88f, 14f),
        cornerRadius = CornerRadius(3f), alpha = alpha
    )
    withTransform({ transform(PainterArt.skewCanvas) }) {
        drawRoundRect(
            color = Color(0xFF8C532A), topLeft = Offset(288f, 450f), size = Size(162f, 16f),
            cornerRadius = CornerRadius(4f), alpha = alpha
        )
    }
    // 7) Hand + paintbrush — ONE rigid group swinging around the brush grip (158, 368)
    // (translate ± brushTx/brushTy, rotate ± 9° brushRot), the brush itself at the exact
    // SVG translate(158,368) rotate(22).
    withTransform({
        translate(left = p.brushTx, top = p.brushTy)
        rotate(degrees = p.brushRot, pivot = Offset(PainterArt.BRUSH_PIVOT_X, PainterArt.BRUSH_PIVOT_Y))
    }) {
        withTransform({
            translate(left = 158f, top = 368f)
            rotate(degrees = 22f, pivot = Offset.Zero)
        }) {
            drawPath(path = PainterArt.brushHandle, brush = PainterArt.brushHandleBrush, alpha = alpha)
            drawRoundRect(
                color = Color(0xFFCFC8C4), topLeft = Offset(54f, -11f), size = Size(28f, 22f),
                cornerRadius = CornerRadius(3f), alpha = alpha
            )
            drawPath(path = PainterArt.bristles, color = Color(0xFF4A342A), alpha = alpha)
            drawPath(path = PainterArt.paintCoral, color = Color(0xFFFF6D4D), alpha = alpha)
            drawPath(path = PainterArt.paintGold, color = Color(0xFFFFD166), alpha = alpha)
        }
        drawPath(path = PainterArt.hand, brush = PainterArt.handBrush, alpha = alpha)
        drawPath(
            path = PainterArt.handCrease, color = Color(0xFF6B423A), alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the painter icon
 * (app_icon_painter.svg, v2.5.5): beret, happy eyes & smile, cheek smudge, paint cup, wooden
 * palette, easel & raw canvas back, and the hand + paintbrush. Every SVG `objectBoundingBox`
 * gradient is mapped onto the element's own tight bounding box in local (pre-transform)
 * coordinates, exactly like an SVG renderer.
 */
private object PainterArt {
    const val BERET_X = PainterMotion.BERET_X
    const val BERET_Y = PainterMotion.BERET_Y
    const val PALETTE_X = PainterMotion.PALETTE_X
    const val PALETTE_Y = PainterMotion.PALETTE_Y
    const val CUP_X = PainterMotion.CUP_X
    const val CUP_Y = PainterMotion.CUP_Y
    const val BRUSH_PIVOT_X = PainterMotion.BRUSH_PIVOT_X
    const val BRUSH_PIVOT_Y = PainterMotion.BRUSH_PIVOT_Y

    /** Eye squish pivots (each happy eye scales vertically around its own centre). */
    val LEFT_EYE_PIVOT = Offset(164f, 247f)
    val RIGHT_EYE_PIVOT = Offset(351f, 239f)
    /** Smile width pulse pivot (smile centre). */
    val MOUTH_PIVOT = Offset(256f, 296f)

    /** skewY(-8) matrix for the canvas back and its lower shelf ledge. */
    val skewCanvas: Matrix = Matrix().apply { this[1, 0] = -0.14054083f }

    // ---- beret (local coordinates of translate(116,118) rotate(-22)) ----
    val beretHighlight: Path = Path().apply {
        moveTo(-68f, -8f)
        cubicTo(-44f, -34f, 40f, -34f, 68f, -8f)
    }
    val beretStem: Path = Path().apply {
        moveTo(-2f, -34f)
        cubicTo(-4f, -48f, -10f, -56f, -14f, -58f)
    }
    val beretBrim: Path = Path().apply {
        moveTo(-62f, 20f)
        cubicTo(-20f, 34f, 20f, 34f, 62f, 20f)
    }
    val beretBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF4D4444), 0.45f to Color(0xFF2B2424), 1f to Color(0xFF171212),
        start = Offset(-86f, -38f), end = Offset(86f, 38f)
    )

    // ---- happy painting eyes & smile ----
    val leftEye: Path = Path().apply {
        moveTo(104f, 276f)
        cubicTo(110f, 236f, 140f, 214f, 174f, 218f)
        cubicTo(202f, 222f, 222f, 246f, 224f, 276f)
        cubicTo(204f, 260f, 180f, 256f, 158f, 260f)
        cubicTo(138f, 264f, 120f, 272f, 104f, 276f)
        close()
    }
    val rightEye: Path = Path().apply {
        moveTo(294f, 266f)
        cubicTo(298f, 228f, 326f, 206f, 358f, 210f)
        cubicTo(386f, 214f, 406f, 238f, 408f, 268f)
        cubicTo(388f, 252f, 366f, 248f, 344f, 252f)
        cubicTo(324f, 256f, 308f, 262f, 294f, 266f)
        close()
    }
    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(232f, 288f)
        cubicTo(238f, 304f + curveOffset, 274f, 304f + curveOffset, 280f, 288f)
    }
    val leftEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 218f, endY = 276f
    )
    val rightEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 210f, endY = 268f
    )
    val smileBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 288f, endY = 304f
    )

    // ---- paint cup (local coordinates of translate(186,464)) ----
    val cupBody: Path = Path().apply {
        moveTo(-26f, 0f)
        lineTo(-22f, 48f)
        lineTo(22f, 48f)
        lineTo(26f, 0f)
        close()
    }
    val cupDrip: Path = Path().apply {
        moveTo(14f, 4f)
        cubicTo(14f, 14f, 20f, 18f, 22f, 10f)
        close()
    }

    // ---- wooden palette (local coordinates of translate(432,396) rotate(-14)) ----
    val palette: Path = Path().apply {
        moveTo(-68f, -10f)
        cubicTo(-64f, -48f, -12f, -64f, 34f, -52f)
        cubicTo(72f, -42f, 88f, -10f, 74f, 22f)
        cubicTo(62f, 48f, 22f, 60f, -18f, 52f)
        cubicTo(-34f, 48f, -38f, 32f, -26f, 24f)
        cubicTo(-14f, 16f, -24f, 6f, -42f, 12f)
        cubicTo(-58f, 18f, -70f, 8f, -68f, -10f)
        close()
    }
    val paletteBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFE0AE7E), 0.6f to Color(0xFFBD814F), 1f to Color(0xFF8F592E),
        start = Offset(-68f, -54f), end = Offset(76f, 60f)
    )

    // ---- canvas back & wooden stretcher bars ----
    val canvasBackBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFEFE4D2), 1f to Color(0xFFD7C3A5),
        start = Offset(0f, 0f), end = Offset(144f, 150f)
    )
    val stretcherOuterBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFD8B384), 1f to Color(0xFFB08454), startY = 0f, endY = 150f
    )
    val stretcherCrossBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFD8B384), 1f to Color(0xFFB08454), startY = 68f, endY = 82f
    )
    val legLeftBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFC98A55), 0.5f to Color(0xFF9A5C30), 1f to Color(0xFF693A1A),
        start = Offset(316f, 290f), end = Offset(332f, 522f)
    )
    val legRightBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFC98A55), 0.5f to Color(0xFF9A5C30), 1f to Color(0xFF693A1A),
        start = Offset(406f, 290f), end = Offset(422f, 522f)
    )

    // ---- paintbrush & hand (brush in local coordinates of translate(158,368) rotate(22)) ----
    val brushHandle: Path = Path().apply {
        moveTo(-96f, -6f)
        lineTo(56f, -11f)
        lineTo(56f, 11f)
        lineTo(-96f, 6f)
        close()
    }
    val bristles: Path = Path().apply {
        moveTo(82f, -11f)
        cubicTo(102f, -12f, 122f, -4f, 134f, 2f)
        cubicTo(118f, 14f, 98f, 16f, 82f, 11f)
        close()
    }
    val paintCoral: Path = Path().apply {
        moveTo(106f, -5f)
        cubicTo(120f, -2f, 130f, 2f, 134f, 2f)
        cubicTo(122f, 10f, 112f, 11f, 102f, 8f)
        close()
    }
    val paintGold: Path = Path().apply {
        moveTo(118f, 0f)
        cubicTo(126f, 1f, 131f, 2f, 134f, 2f)
        cubicTo(128f, 6f, 122f, 8f, 116f, 7f)
        close()
    }
    val brushHandleBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFC98A55), 0.5f to Color(0xFF9A5C30), 1f to Color(0xFF693A1A),
        start = Offset(-96f, -11f), end = Offset(56f, 11f)
    )
    val hand: Path = Path().apply {
        moveTo(28f, 398f)
        cubicTo(38f, 430f, 88f, 456f, 136f, 446f)
        cubicTo(162f, 440f, 178f, 418f, 172f, 396f)
        cubicTo(166f, 376f, 144f, 368f, 122f, 374f)
        cubicTo(96f, 382f, 74f, 398f, 52f, 384f)
        close()
    }
    val handCrease: Path = Path().apply {
        moveTo(116f, 378f)
        cubicTo(138f, 370f, 162f, 376f, 168f, 394f)
    }
    val handBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF4A2B26), 0.5f to Color(0xFF26110E), 1f to Color(0xFF160605),
        start = Offset(28f, 370f), end = Offset(172f, 452f)
    )
}

// =====================================================================================
// v2.7.1 — thinking pose (app_icon_think_pose.svg): thought bubble + 3-dot wave + hands
// =====================================================================================

/**
 * v2.7.1 — thinking-pose layers of app_icon_think_pose.svg, drawn in 512×512 viewBox units and
 * faded by [alpha] (= thinkingBlend).
 *
 * In exact SVG z-order on top of the stationary head silhouette: the thought bubble with its
 * two trail dots and three coral dots (floats / breathes, dots pulse left → right), the
 * half-moon eyes & small smile (pensive upward/around glance), and the symmetrical pair of
 * hands resting under the chin (gentle vertical bob + subtle mirrored inward tilt).
 */
private fun DrawScope.drawThinkPoseMark(p: ThinkPoseFrame, alpha: Float) {
    // 1) Thought bubble + trail dots + 3 living coral dots — gently floats & breathes.
    withTransform({
        scale(
            scaleX = p.bubbleScale, scaleY = p.bubbleScale,
            pivot = Offset(ThinkPoseMotion.BUBBLE_X, ThinkPoseMotion.BUBBLE_Y)
        )
        translate(left = 0f, top = p.bubbleTy)
    }) {
        // Trail dots lag subtly behind the bubble.
        withTransform({ translate(left = p.trailTx, top = p.trailTy) }) {
            drawCircle(color = ThinkPoseArt.bubbleColor, radius = 5f, center = Offset(152f, 176f), alpha = alpha)
            drawCircle(color = ThinkPoseArt.bubbleColor, radius = 8f, center = Offset(136f, 158f), alpha = alpha)
        }
        drawPath(path = ThinkPoseArt.bubble, color = ThinkPoseArt.bubbleColor, alpha = alpha)
        // 3 coral dots (#F2947E) — sequential left → right pulse wave (radius + opacity).
        for (i in 0 until ThinkPoseMotion.DOT_COUNT) {
            val wave = p.dotWave.getOrElse(i) { 0.5f }
            val r = ThinkPoseArt.DOT_BASE_R * (0.78f + 0.44f * wave)
            drawCircle(
                color = ThinkPoseArt.dotColor,
                radius = r,
                center = Offset(ThinkPoseArt.DOT_X[i], ThinkPoseArt.DOT_Y),
                alpha = (0.55f + 0.45f * wave) * alpha
            )
        }
    }
    // 2) Eyes & smile — pensive upward/around glance, soft smile breathe.
    withTransform({ translate(left = p.eyeTx, top = p.eyeTy) }) {
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = ThinkPoseArt.LEFT_EYE_PIVOT) }) {
            drawPath(path = ThinkPoseArt.leftEye, brush = ThinkPoseArt.leftEyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = ThinkPoseArt.RIGHT_EYE_PIVOT) }) {
            drawPath(path = ThinkPoseArt.rightEye, brush = ThinkPoseArt.rightEyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = p.smileScaleX, scaleY = 1f, pivot = ThinkPoseArt.MOUTH_PIVOT) }) {
            drawPath(
                path = ThinkPoseArt.smilePath(p.smileCurve), brush = ThinkPoseArt.smileBrush, alpha = alpha,
                style = Stroke(width = 17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
    // 3) Both hands resting under the chin — gentle vertical bob + subtle mirrored inward tilt.
    withTransform({ translate(left = 0f, top = p.handTy) }) {
        withTransform({
            rotate(degrees = p.handInRot, pivot = Offset(ThinkPoseMotion.HAND_LEFT_PIVOT_X, ThinkPoseMotion.HAND_PIVOT_Y))
        }) {
            drawPath(path = ThinkPoseArt.leftHand, brush = ThinkPoseArt.leftHandBrush, alpha = alpha)
            drawPath(
                path = ThinkPoseArt.leftHandHighlight, color = Color(0xFF73423A), alpha = 0.45f * alpha,
                style = Stroke(width = 3.5f, cap = StrokeCap.Round)
            )
        }
        withTransform({
            rotate(degrees = -p.handInRot, pivot = Offset(ThinkPoseMotion.HAND_RIGHT_PIVOT_X, ThinkPoseMotion.HAND_PIVOT_Y))
        }) {
            drawPath(path = ThinkPoseArt.rightHand, brush = ThinkPoseArt.rightHandBrush, alpha = alpha)
            drawPath(
                path = ThinkPoseArt.rightHandHighlight, color = Color(0xFF73423A), alpha = 0.45f * alpha,
                style = Stroke(width = 3.5f, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the thinking pose
 * (app_icon_think_pose.svg, v2.7.1): thought bubble + trail dots + 3 coral dots, half-moon
 * eyes & smile, and the two hands resting under the chin. Every SVG `objectBoundingBox`
 * gradient is mapped onto the element's own tight bounding box in viewBox units. The SVG
 * drop-shadow filters are not drawn — same flat rendering as the other marks.
 */
private object ThinkPoseArt {
    val bubbleColor = Color(0xFFFFF2EE)
    val dotColor = Color(0xFFF2947E)
    const val DOT_BASE_R = 5.5f
    val DOT_X = floatArrayOf(86f, 106f, 126f)
    const val DOT_Y = 112f

    /** Eyes scale around their top eyelid line (y = 270) and each eye's own centre x. */
    val LEFT_EYE_PIVOT = Offset(151f, 270f)
    val RIGHT_EYE_PIVOT = Offset(361f, 270f)
    /** Smile width pulse pivot. */
    val MOUTH_PIVOT = Offset(256f, 333f)

    // ---- exact SVG paths from app_icon_think_pose.svg ----
    val bubble: Path = Path().apply {
        moveTo(96f, 64f)
        cubicTo(78f, 64f, 64f, 78f, 66f, 94f)
        cubicTo(50f, 98f, 42f, 114f, 48f, 128f)
        cubicTo(52f, 142f, 66f, 150f, 82f, 148f)
        cubicTo(90f, 156f, 106f, 160f, 120f, 154f)
        cubicTo(134f, 156f, 148f, 146f, 152f, 132f)
        cubicTo(166f, 128f, 172f, 112f, 166f, 98f)
        cubicTo(162f, 84f, 148f, 74f, 134f, 76f)
        cubicTo(124f, 66f, 110f, 64f, 96f, 64f)
        close()
    }

    val leftEye: Path = Path().apply {
        moveTo(88f, 286f)
        cubicTo(84f, 278f, 92f, 270f, 104f, 270f)
        lineTo(198f, 270f)
        cubicTo(210f, 270f, 218f, 278f, 214f, 288f)
        cubicTo(206f, 324f, 180f, 346f, 148f, 346f)
        cubicTo(118f, 346f, 94f, 320f, 88f, 286f)
        close()
    }

    val rightEye: Path = Path().apply {
        moveTo(298f, 288f)
        cubicTo(294f, 278f, 302f, 270f, 314f, 270f)
        lineTo(408f, 270f)
        cubicTo(420f, 270f, 428f, 278f, 424f, 286f)
        cubicTo(418f, 320f, 394f, 346f, 364f, 346f)
        cubicTo(332f, 346f, 306f, 324f, 298f, 288f)
        close()
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(236f, 333f)
        cubicTo(238f, 350f + curveOffset, 274f, 350f + curveOffset, 276f, 333f)
    }

    val leftHand: Path = Path().apply {
        moveTo(136f, 522f)
        cubicTo(142f, 462f, 166f, 418f, 200f, 402f)
        cubicTo(220f, 394f, 240f, 404f, 246f, 424f)
        cubicTo(250f, 440f, 238f, 456f, 224f, 468f)
        cubicTo(212f, 480f, 208f, 500f, 208f, 522f)
        close()
    }

    val leftHandHighlight: Path = Path().apply {
        moveTo(192f, 406f)
        cubicTo(210f, 396f, 232f, 400f, 242f, 418f)
    }

    val rightHand: Path = Path().apply {
        moveTo(376f, 522f)
        cubicTo(370f, 462f, 346f, 418f, 312f, 402f)
        cubicTo(292f, 394f, 272f, 404f, 266f, 424f)
        cubicTo(262f, 440f, 274f, 456f, 288f, 468f)
        cubicTo(300f, 480f, 304f, 500f, 304f, 522f)
        close()
    }

    val rightHandHighlight: Path = Path().apply {
        moveTo(320f, 406f)
        cubicTo(302f, 396f, 280f, 400f, 270f, 418f)
    }

    // ---- exact SVG gradients (objectBoundingBox → 512 viewBox start/end) ----
    val leftEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 270f, endY = 346f
    )
    val rightEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 270f, endY = 346f
    )
    val smileBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 333f, endY = 346f
    )
    // hand-grad: diagonal #3D1D19 0% → #24100E 45% → #160605 100% per hand bbox.
    val leftHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(136f, 399f), end = Offset(247f, 522f)
    )
    val rightHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(265f, 399f), end = Offset(376f, 522f)
    )
}

// =====================================================================================
// v2.7.1 — writing laptop (app_icon_writing.svg): typing hands, screen glow, Solar emblem
// =====================================================================================

/**
 * v2.7.1 — writing-layer of app_icon_writing.svg, drawn in 512×512 viewBox units and faded by
 * [alpha] (= writingBlend).
 *
 * In exact SVG z-order on top of the stationary head silhouette: the warm screen glow
 * reflected onto the face (pulses softly), the half-moon eyes & small smile (track side to
 * side with an occasional blink), the two hands tapping alternately up/down behind the laptop
 * lid, and the laptop itself — base edge, sleek aluminum lid, chamfer highlight and the
 * minimal glowing Solar emblem with its expanding halo ring.
 */
private fun DrawScope.drawWritingMark(p: WritingFrame, alpha: Float) {
    // 1) Warm screen glow reflected onto the face — pulses softly as words appear.
    withTransform({
        scale(scaleX = 1f, scaleY = WritingArt.GLOW_SCALE_Y, pivot = Offset(WritingArt.GLOW_CX, WritingArt.GLOW_CY))
    }) {
        drawCircle(
            brush = WritingArt.screenGlowBrush, radius = WritingArt.GLOW_RADIUS,
            center = Offset(WritingArt.GLOW_CX, WritingArt.GLOW_CY), alpha = p.glowAlpha * alpha
        )
    }
    // 2) Eyes & smile — track side to side / down at the screen, occasional blink.
    withTransform({ translate(left = p.eyeTx, top = p.eyeTy) }) {
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = WritingArt.LEFT_EYE_PIVOT) }) {
            drawPath(path = WritingArt.leftEye, brush = WritingArt.leftEyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = WritingArt.RIGHT_EYE_PIVOT) }) {
            drawPath(path = WritingArt.rightEye, brush = WritingArt.rightEyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = p.smileScaleX, scaleY = 1f, pivot = WritingArt.MOUTH_PIVOT) }) {
            drawPath(
                path = WritingArt.smilePath(p.smileCurve), brush = WritingArt.smileBrush, alpha = alpha,
                style = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
    // 3) Hands typing behind the laptop lid — alternate up/down taps.
    withTransform({ translate(left = 0f, top = p.handLeftTy) }) {
        drawPath(path = WritingArt.leftHand, brush = WritingArt.leftHandBrush, alpha = alpha)
        drawPath(
            path = WritingArt.leftHandCrease, color = Color(0xFF6E433B), alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
    withTransform({ translate(left = 0f, top = p.handRightTy) }) {
        drawPath(path = WritingArt.rightHand, brush = WritingArt.rightHandBrush, alpha = alpha)
        drawPath(
            path = WritingArt.rightHandCrease, color = Color(0xFF6E433B), alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
    // 4) Laptop: base edge → aluminum lid → chamfer highlight → breathing Solar emblem.
    drawPath(path = WritingArt.baseEdge, brush = WritingArt.baseBrush, alpha = alpha)
    drawRoundRect(
        brush = WritingArt.lidBrush, topLeft = Offset(116f, 346f), size = Size(280f, 140f),
        cornerRadius = CornerRadius(16f), alpha = alpha
    )
    drawPath(
        path = WritingArt.chamfer, color = Color(0xFFE0E6EB), alpha = 0.6f * alpha,
        style = Stroke(width = 2.5f, cap = StrokeCap.Round)
    )
    drawCircle(
        color = Color(0xFFFF8364), radius = p.emblemRadius,
        center = Offset(WritingMotion.EMBLEM_X, WritingMotion.EMBLEM_Y), alpha = p.emblemAlpha * alpha
    )
    drawCircle(
        color = Color(0xFFFFE5D4), radius = p.haloRadius,
        center = Offset(WritingMotion.EMBLEM_X, WritingMotion.EMBLEM_Y),
        style = Stroke(width = 2f), alpha = p.haloAlpha * alpha
    )
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the writing laptop icon
 * (app_icon_writing.svg, v2.7.1): screen glow, half-moon eyes & smile, typing hands, laptop
 * base edge, lid, chamfer and Solar emblem. Every SVG `objectBoundingBox` gradient is mapped
 * onto the element's own tight bounding box in viewBox units. The SVG drop-shadow filters are
 * not drawn — same flat rendering as the other marks.
 */
private object WritingArt {
    /** Eyes scale around their top eyelid line (y = 252) and each eye's own centre x. */
    val LEFT_EYE_PIVOT = Offset(151f, 252f)
    val RIGHT_EYE_PIVOT = Offset(361f, 252f)
    /** Smile width pulse pivot. */
    val MOUTH_PIVOT = Offset(256f, 312f)

    /** screen-glow: radialGradient cx 50% cy 100% r 70% of the ellipse bbox (360×240). */
    const val GLOW_CX = 256f
    const val GLOW_CY = 480f
    const val GLOW_RADIUS = 0.70f * 360f
    const val GLOW_SCALE_Y = 240f / 360f

    // ---- exact SVG paths from app_icon_writing.svg ----
    val leftEye: Path = Path().apply {
        moveTo(88f, 268f)
        cubicTo(84f, 260f, 92f, 252f, 104f, 252f)
        lineTo(198f, 252f)
        cubicTo(210f, 252f, 218f, 260f, 214f, 270f)
        cubicTo(206f, 306f, 180f, 328f, 148f, 328f)
        cubicTo(118f, 328f, 94f, 302f, 88f, 268f)
        close()
    }

    val rightEye: Path = Path().apply {
        moveTo(298f, 270f)
        cubicTo(294f, 260f, 302f, 252f, 314f, 252f)
        lineTo(408f, 252f)
        cubicTo(420f, 252f, 428f, 260f, 424f, 268f)
        cubicTo(418f, 302f, 394f, 328f, 364f, 328f)
        cubicTo(332f, 328f, 306f, 306f, 298f, 270f)
        close()
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(236f, 312f)
        cubicTo(238f, 328f + curveOffset, 274f, 328f + curveOffset, 276f, 312f)
    }

    val leftHand: Path = Path().apply {
        moveTo(118f, 386f)
        cubicTo(122f, 362f, 148f, 352f, 168f, 362f)
        cubicTo(182f, 370f, 186f, 388f, 180f, 404f)
        close()
    }

    val leftHandCrease: Path = Path().apply {
        moveTo(134f, 364f)
        cubicTo(148f, 358f, 164f, 362f, 172f, 374f)
    }

    val rightHand: Path = Path().apply {
        moveTo(394f, 386f)
        cubicTo(390f, 362f, 364f, 352f, 344f, 362f)
        cubicTo(330f, 370f, 326f, 388f, 332f, 404f)
        close()
    }

    val rightHandCrease: Path = Path().apply {
        moveTo(378f, 364f)
        cubicTo(364f, 358f, 348f, 362f, 340f, 374f)
    }

    /** Laptop base edge (rounded trapezoid below the lid). */
    val baseEdge: Path = Path().apply {
        moveTo(102f, 478f)
        lineTo(410f, 478f)
        cubicTo(418f, 478f, 424f, 484f, 422f, 490f)
        cubicTo(420f, 496f, 412f, 500f, 402f, 500f)
        lineTo(110f, 500f)
        cubicTo(100f, 500f, 92f, 496f, 90f, 490f)
        cubicTo(88f, 484f, 94f, 478f, 102f, 478f)
        close()
    }

    /** Subtle top chamfer highlight on the lid (stroke 2.5 round, alpha 0.6). */
    val chamfer: Path = Path().apply {
        moveTo(134f, 348f)
        lineTo(378f, 348f)
    }

    // ---- exact SVG gradients (objectBoundingBox → 512 viewBox start/end) ----
    // screen-glow: #FFF3E0 0.35 → #FFD1B3 0.12 (50%) → #FF6D4D 0 (100%), r 70% of bbox width.
    val screenGlowBrush: Brush = Brush.radialGradient(
        0f to Color(0x59FFF3E0), 0.5f to Color(0x1FFFD1B3), 1f to Color(0x00FF6D4D),
        center = Offset(GLOW_CX, GLOW_CY), radius = GLOW_RADIUS
    )
    val leftEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 252f, endY = 328f
    )
    val rightEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 252f, endY = 328f
    )
    val smileBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 312f, endY = 325f
    )
    // hand-grad: diagonal #3D1D19 0% → #24100E 50% → #160605 100% per hand bbox.
    val leftHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.5f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(118f, 358f), end = Offset(183f, 404f)
    )
    val rightHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.5f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(329f, 358f), end = Offset(394f, 404f)
    )
    // laptop-base: vertical #9CA5AE → #69717A (bbox y 478..500).
    val baseBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFF9CA5AE), 1f to Color(0xFF69717A), startY = 478f, endY = 500f
    )
    // laptop-lid: vertical #B0B9C2 0% → #838D96 55% → #586068 100% (bbox y 346..486).
    val lidBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFB0B9C2), 0.55f to Color(0xFF838D96), 1f to Color(0xFF586068),
        startY = 346f, endY = 486f
    )
}

// =====================================================================================
// v2.7.1 — reading page (app_icon_reading_page.svg): open paper, scanning eyes, highlight
// =====================================================================================

/**
 * v2.7.1 — reading-page layers of app_icon_reading_page.svg, drawn in 512×512 viewBox units
 * and faded by [alpha] (= readingBlend).
 *
 * In exact SVG z-order on top of the stationary head silhouette: the half-moon eyes (& small
 * smile) scanning the pages, then the open cream paper held with both hands — left & right
 * page fills, the warm highlight band sweeping down the text lines (clipped inside each
 * page and drawn under the ink), the center spine crease, the minimalist curved text lines
 * and the symmetrical pair of hands. The paper and both hands share one gentle bob/tilt.
 */
private fun DrawScope.drawReadingPageMark(p: ReadingPageFrame, alpha: Float) {
    // 1) Eyes scan: left page → blink-jump to right page → scan → gentle return.
    withTransform({ translate(left = p.eyeTx, top = p.eyeTy) }) {
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = ReadingPageArt.LEFT_EYE_PIVOT) }) {
            drawPath(path = ReadingPageArt.leftEye, brush = ReadingPageArt.leftEyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = ReadingPageArt.RIGHT_EYE_PIVOT) }) {
            drawPath(path = ReadingPageArt.rightEye, brush = ReadingPageArt.rightEyeBrush, alpha = alpha)
        }
    }
    withTransform({ scale(scaleX = p.smileScaleX, scaleY = 1f, pivot = ReadingPageArt.MOUTH_PIVOT) }) {
        drawPath(
            path = ReadingPageArt.smilePath(p.smileCurve), brush = ReadingPageArt.smileBrush, alpha = alpha,
            style = Stroke(width = 17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    // 2) Open paper + both hands bob / tilt together as Solar reads.
    withTransform({
        translate(left = 0f, top = p.pageTy)
        rotate(degrees = p.pageRot, pivot = Offset(ReadingPageMotion.PAGE_PIVOT_X, ReadingPageMotion.PAGE_PIVOT_Y))
    }) {
        // Left page fill + clipped warm highlight band.
        clipPath(ReadingPageArt.leftPage) {
            drawPath(path = ReadingPageArt.leftPage, brush = ReadingPageArt.leftPageBrush, alpha = alpha)
            if (p.highlightAlpha > 0f) {
                drawRoundRect(
                    color = ReadingPageArt.highlightColor,
                    topLeft = Offset(ReadingPageArt.HIGHLIGHT_X, p.highlightY - ReadingPageArt.HIGHLIGHT_HALF),
                    size = Size(ReadingPageArt.HIGHLIGHT_W, ReadingPageArt.HIGHLIGHT_H),
                    cornerRadius = CornerRadius(10f), alpha = p.highlightAlpha * alpha
                )
            }
        }
        // Right page fill + clipped warm highlight band.
        clipPath(ReadingPageArt.rightPage) {
            drawPath(path = ReadingPageArt.rightPage, brush = ReadingPageArt.rightPageBrush, alpha = alpha)
            if (p.highlightAlpha > 0f) {
                drawRoundRect(
                    color = ReadingPageArt.highlightColor,
                    topLeft = Offset(ReadingPageArt.HIGHLIGHT_X, p.highlightY - ReadingPageArt.HIGHLIGHT_HALF),
                    size = Size(ReadingPageArt.HIGHLIGHT_W, ReadingPageArt.HIGHLIGHT_H),
                    cornerRadius = CornerRadius(10f), alpha = p.highlightAlpha * alpha
                )
            }
        }
        // Center spine crease.
        drawPath(
            path = ReadingPageArt.spine, color = Color(0xFFCBB79D), alpha = alpha,
            style = Stroke(width = 3f)
        )
        // Minimalist curved text lines (left #CBB8A0, right #C4B199, stroke 6 round cap).
        drawPath(
            path = ReadingPageArt.leftText, color = Color(0xFFCBB8A0), alpha = alpha,
            style = Stroke(width = 6f, cap = StrokeCap.Round)
        )
        drawPath(
            path = ReadingPageArt.rightText, color = Color(0xFFC4B199), alpha = alpha,
            style = Stroke(width = 6f, cap = StrokeCap.Round)
        )
        // Symmetrical hands holding the sides of the paper.
        drawPath(path = ReadingPageArt.leftHand, brush = ReadingPageArt.leftHandBrush, alpha = alpha)
        drawPath(
            path = ReadingPageArt.leftHandCrease, color = Color(0xFF6E433B), alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
        drawPath(path = ReadingPageArt.rightHand, brush = ReadingPageArt.rightHandBrush, alpha = alpha)
        drawPath(
            path = ReadingPageArt.rightHandCrease, color = Color(0xFF6E433B), alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the reading-page icon
 * (app_icon_reading_page.svg, v2.7.1): half-moon eyes & smile, left/right pages, spine,
 * curved text lines and the two hands holding the paper. Every SVG `objectBoundingBox`
 * gradient is mapped onto the element's own tight bounding box in viewBox units. The SVG
 * drop-shadow filters are not drawn — same flat rendering as the other marks.
 */
private object ReadingPageArt {
    /** Eyes scale around their top eyelid line (y = 252) and each eye's own centre x. */
    val LEFT_EYE_PIVOT = Offset(151f, 252f)
    val RIGHT_EYE_PIVOT = Offset(361f, 252f)
    /** Smile width pulse pivot. */
    val MOUTH_PIVOT = Offset(256f, 312f)

    /** Warm reading-highlight band across both pages (512-space). */
    val highlightColor = Color(0xFFFFF2C2)
    const val HIGHLIGHT_X = 118f
    const val HIGHLIGHT_W = 276f
    const val HIGHLIGHT_H = 20f
    const val HIGHLIGHT_HALF = HIGHLIGHT_H / 2f

    // ---- exact SVG paths from app_icon_reading_page.svg ----
    val leftEye: Path = Path().apply {
        moveTo(88f, 268f)
        cubicTo(84f, 260f, 92f, 252f, 104f, 252f)
        lineTo(198f, 252f)
        cubicTo(210f, 252f, 218f, 260f, 214f, 270f)
        cubicTo(206f, 306f, 180f, 328f, 148f, 328f)
        cubicTo(118f, 328f, 94f, 302f, 88f, 268f)
        close()
    }

    val rightEye: Path = Path().apply {
        moveTo(298f, 270f)
        cubicTo(294f, 260f, 302f, 252f, 314f, 252f)
        lineTo(408f, 252f)
        cubicTo(420f, 252f, 428f, 260f, 424f, 268f)
        cubicTo(418f, 302f, 394f, 328f, 364f, 328f)
        cubicTo(332f, 328f, 306f, 306f, 298f, 270f)
        close()
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(236f, 312f)
        cubicTo(238f, 329f + curveOffset, 274f, 329f + curveOffset, 276f, 312f)
    }

    val leftPage: Path = Path().apply {
        moveTo(256f, 382f)
        cubicTo(210f, 356f, 152f, 346f, 98f, 352f)
        lineTo(106f, 492f)
        cubicTo(158f, 486f, 212f, 496f, 256f, 516f)
        close()
    }

    val rightPage: Path = Path().apply {
        moveTo(256f, 382f)
        cubicTo(302f, 356f, 360f, 346f, 414f, 352f)
        lineTo(406f, 492f)
        cubicTo(354f, 486f, 300f, 496f, 256f, 516f)
        close()
    }

    val spine: Path = Path().apply {
        moveTo(256f, 382f)
        lineTo(256f, 516f)
    }

    val leftText: Path = Path().apply {
        moveTo(124f, 380f); quadraticTo(178f, 372f, 232f, 394f)
        moveTo(126f, 402f); quadraticTo(178f, 394f, 232f, 416f)
        moveTo(128f, 424f); quadraticTo(170f, 417f, 212f, 432f)
        moveTo(130f, 448f); quadraticTo(180f, 440f, 232f, 462f)
        moveTo(132f, 470f); quadraticTo(172f, 464f, 206f, 476f)
    }

    val rightText: Path = Path().apply {
        moveTo(388f, 380f); quadraticTo(334f, 372f, 280f, 394f)
        moveTo(386f, 402f); quadraticTo(334f, 394f, 280f, 416f)
        moveTo(384f, 424f); quadraticTo(342f, 417f, 300f, 432f)
        moveTo(382f, 448f); quadraticTo(332f, 440f, 280f, 462f)
        moveTo(380f, 470f); quadraticTo(340f, 464f, 306f, 476f)
    }

    val leftHand: Path = Path().apply {
        moveTo(78f, 416f)
        cubicTo(102f, 406f, 134f, 414f, 144f, 436f)
        cubicTo(152f, 456f, 136f, 478f, 108f, 480f)
        cubicTo(84f, 482f, 68f, 464f, 68f, 442f)
        cubicTo(68f, 428f, 72f, 420f, 78f, 416f)
        close()
    }

    val leftHandCrease: Path = Path().apply {
        moveTo(88f, 422f)
        cubicTo(108f, 414f, 130f, 420f, 138f, 436f)
    }

    val rightHand: Path = Path().apply {
        moveTo(434f, 416f)
        cubicTo(410f, 406f, 378f, 414f, 368f, 436f)
        cubicTo(360f, 456f, 376f, 478f, 404f, 480f)
        cubicTo(428f, 482f, 444f, 464f, 444f, 442f)
        cubicTo(444f, 428f, 440f, 420f, 434f, 416f)
        close()
    }

    val rightHandCrease: Path = Path().apply {
        moveTo(424f, 422f)
        cubicTo(404f, 414f, 382f, 420f, 374f, 436f)
    }

    // ---- exact SVG gradients (objectBoundingBox → 512 viewBox start/end) ----
    // page-left: diagonal (0,0 → 100%,100%) #FFFBF5 0% → #F5EBDC 75% → #E2D3BE 100%.
    val leftPageBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFFFFBF5), 0.75f to Color(0xFFF5EBDC), 1f to Color(0xFFE2D3BE),
        start = Offset(98f, 350f), end = Offset(256f, 516f)
    )
    // page-right: diagonal (100%,0 → 0,100%) #FFF8EE 0% → #EFE3D1 75% → #D9C8B0 100%.
    val rightPageBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFFFF8EE), 0.75f to Color(0xFFEFE3D1), 1f to Color(0xFFD9C8B0),
        start = Offset(414f, 350f), end = Offset(256f, 516f)
    )
    val leftEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 252f, endY = 328f
    )
    val rightEyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 252f, endY = 328f
    )
    val smileBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 312f, endY = 326f
    )
    // hand-grad: diagonal #3D1D19 0% → #24100E 45% → #160605 100% per hand bbox.
    val leftHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(68f, 412f), end = Offset(146f, 480f)
    )
    val rightHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(366f, 412f), end = Offset(444f, 480f)
    )
}

// =====================================================================================
// v2.8.0 — device connection icon (app_icon_device.svg): held phone, glow, floating icons
// =====================================================================================

/**
 * v2.8.0 — device-layer of app_icon_device.svg, drawn in 512×512 viewBox units and faded by
 * [alpha] (= deviceBlend).
 *
 * In exact SVG z-order on top of the stationary head silhouette: the two subtle orbit arcs
 * (breathing opacity), the soft phone screen glow reflected onto the face (pulsing), the eyes
 * glancing down/around at the phone with an occasional blink + soft smile breathe, the two
 * hands and the smartphone backplate (camera island, lenses, flash, mic, breathing Solar
 * emblem + halo) bobbing and tilting together as one rigid group, and the 3 floating
 * frosted-glass icons — Phone call, Message bubble, Calendar — each floating out of phase
 * with a gentle rotation wiggle and a soft glow pulse.
 */
private fun DrawScope.drawDeviceMark(p: DeviceFrame, alpha: Float) {
    // 1) Subtle orbit arcs behind the character — breathe gently.
    drawPath(
        path = DeviceArt.orbitArc1, color = DeviceArt.orbitColor, alpha = p.orbitAlpha * alpha,
        style = Stroke(width = 2.5f, cap = StrokeCap.Round)
    )
    drawPath(
        path = DeviceArt.orbitArc2, color = DeviceArt.orbitColor, alpha = p.orbitAlpha * alpha,
        style = Stroke(width = 2f, cap = StrokeCap.Round)
    )

    // 2) Soft screen glow reflected onto the face from the phone (pulses gently).
    drawCircle(
        brush = DeviceArt.phoneGlowBrush, radius = 130f, center = Offset(256f, 398f),
        alpha = p.glowAlpha * alpha
    )

    // 3) Eyes glancing down/around at the phone + occasional blink + soft smile breathe.
    withTransform({ translate(left = p.eyeTx, top = p.eyeTy) }) {
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = DeviceArt.LEFT_EYE_PIVOT) }) {
            drawPath(path = DeviceArt.leftEye, brush = DeviceArt.eyeBrush, alpha = alpha)
        }
        withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = DeviceArt.RIGHT_EYE_PIVOT) }) {
            drawPath(path = DeviceArt.rightEye, brush = DeviceArt.eyeBrush, alpha = alpha)
        }
    }
    withTransform({ scale(scaleX = p.smileScaleX, scaleY = 1f, pivot = DeviceArt.MOUTH_PIVOT) }) {
        drawPath(
            path = DeviceArt.smilePath(p.smileCurve), brush = DeviceArt.eyeBrush, alpha = alpha,
            style = Stroke(width = 17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    // 4) Hands + smartphone (one rigid group) gently bob and tilt together.
    withTransform({
        translate(left = 0f, top = p.phoneTy)
        rotate(degrees = p.phoneRot, pivot = Offset(DeviceMotion.PHONE_PIVOT_X, DeviceMotion.PHONE_PIVOT_Y))
    }) {
        // Symmetrical hands behind the phone (holding it toward himself).
        drawPath(path = DeviceArt.leftHand, brush = DeviceArt.leftHandBrush, alpha = alpha)
        drawPath(
            path = DeviceArt.leftHandCrease, color = Color(0xFF6E433B), alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
        drawPath(path = DeviceArt.rightHand, brush = DeviceArt.rightHandBrush, alpha = alpha)
        drawPath(
            path = DeviceArt.rightHandCrease, color = Color(0xFF6E433B), alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )

        // Smartphone backplate facing the camera — exact SVG group translate(216, 368).
        withTransform({ translate(left = 216f, top = 368f) }) {
            drawRoundRect(
                brush = DeviceArt.phoneBackBrush, topLeft = Offset(0f, 0f), size = Size(80f, 132f),
                cornerRadius = CornerRadius(15f), alpha = alpha
            )
            drawRoundRect(
                color = Color(0xFFD4DCE3), topLeft = Offset(0f, 0f), size = Size(80f, 132f),
                cornerRadius = CornerRadius(15f), alpha = alpha, style = Stroke(width = 2.5f)
            )
            // Subtle top rim highlight.
            drawLine(
                color = Color(0xFFEEF3F7), start = Offset(16f, 2f), end = Offset(64f, 2f),
                strokeWidth = 2f, cap = StrokeCap.Round, alpha = 0.65f * alpha
            )
            // Rear camera island.
            drawRoundRect(
                brush = DeviceArt.camBumpBrush, topLeft = Offset(9f, 9f), size = Size(32f, 32f),
                cornerRadius = CornerRadius(9f), alpha = alpha
            )
            drawRoundRect(
                color = Color(0xFF8A949E), topLeft = Offset(9f, 9f), size = Size(32f, 32f),
                cornerRadius = CornerRadius(9f), alpha = alpha, style = Stroke(width = 1f)
            )
            // Top / bottom camera lenses + blue glints.
            drawCircle(color = Color(0xFF181C20), radius = 5.5f, center = Offset(19f, 19f), alpha = alpha)
            drawCircle(
                color = Color(0xFF9AA4AE), radius = 5.5f, center = Offset(19f, 19f),
                alpha = alpha, style = Stroke(width = 1f)
            )
            drawCircle(color = Color(0xFF6EC6FF), radius = 1.5f, center = Offset(17.5f, 17.5f), alpha = 0.65f * alpha)
            drawCircle(color = Color(0xFF181C20), radius = 5.5f, center = Offset(19f, 32f), alpha = alpha)
            drawCircle(
                color = Color(0xFF9AA4AE), radius = 5.5f, center = Offset(19f, 32f),
                alpha = alpha, style = Stroke(width = 1f)
            )
            drawCircle(color = Color(0xFF6EC6FF), radius = 1.5f, center = Offset(17.5f, 30.5f), alpha = 0.65f * alpha)
            // LED flash + microphone dot.
            drawCircle(color = Color(0xFFFFF3D6), radius = 2.6f, center = Offset(32f, 19f), alpha = 0.85f * alpha)
            drawCircle(color = Color(0xFF1E2226), radius = 1.5f, center = Offset(32f, 32f), alpha = 0.8f * alpha)
            // Minimal breathing Solar emblem + halo ring on the back of the phone.
            drawCircle(color = Color(0xFFFF8364), radius = p.emblemRadius, center = Offset(40f, 74f), alpha = p.emblemAlpha * alpha)
            drawCircle(
                color = Color(0xFFFFE5D4), radius = p.haloRadius, center = Offset(40f, 74f),
                alpha = p.haloAlpha * alpha, style = Stroke(width = 1.6f)
            )
        }
    }

    // 5) Floating frosted-glass icons — Phone call, Message bubble, Calendar.
    drawDeviceGlassIcon(
        x = DeviceMotion.CALL_X + p.callTx, y = DeviceMotion.CALL_Y + p.callTy,
        rot = p.callRot, glow = p.callGlow, wide = false, alpha = alpha
    ) {
        // Phone-call glyph — exact SVG transform translate(-4, -2) scale(0.95).
        withTransform({
            translate(left = -4f, top = -2f)
            scale(scaleX = 0.95f, scaleY = 0.95f, pivot = Offset.Zero)
        }) {
            drawPath(path = DeviceArt.callGlyph, color = Color.White, alpha = alpha)
        }
    }
    drawDeviceGlassIcon(
        x = DeviceMotion.MSG_X + p.msgTx, y = DeviceMotion.MSG_Y + p.msgTy,
        rot = p.msgRot, glow = p.msgGlow, wide = true, alpha = alpha
    ) {
        drawPath(path = DeviceArt.msgBubble, color = Color.White, alpha = alpha)
        drawLine(
            color = Color(0xFFFF7E5F), start = Offset(-11f, -4f), end = Offset(11f, -4f),
            strokeWidth = 3f, cap = StrokeCap.Round, alpha = alpha
        )
        drawLine(
            color = Color(0xFFFF7E5F), start = Offset(-11f, 4f), end = Offset(6f, 4f),
            strokeWidth = 3f, cap = StrokeCap.Round, alpha = alpha
        )
    }
    drawDeviceGlassIcon(
        x = DeviceMotion.CAL_X + p.calTx, y = DeviceMotion.CAL_Y + p.calTy,
        rot = p.calRot, glow = p.calGlow, wide = false, alpha = alpha
    ) {
        drawRoundRect(
            color = Color.White, topLeft = Offset(-15f, -12f), size = Size(30f, 27f),
            cornerRadius = CornerRadius(5f), alpha = alpha
        )
        clipPath(DeviceArt.calClip) {
            drawRect(
                color = Color(0xFFFF7E5F), topLeft = Offset(-15f, -12f), size = Size(30f, 9f),
                alpha = alpha
            )
        }
        drawRoundRect(
            color = Color(0xFFFFF2E2), topLeft = Offset(-8f, -16f), size = Size(4f, 7f),
            cornerRadius = CornerRadius(2f), alpha = alpha
        )
        drawRoundRect(
            color = Color(0xFFFFF2E2), topLeft = Offset(4f, -16f), size = Size(4f, 7f),
            cornerRadius = CornerRadius(2f), alpha = alpha
        )
        for (dx in DeviceArt.CAL_DOT_X) for (dy in DeviceArt.CAL_DOT_Y) {
            drawCircle(color = Color(0xFFFF9A76), radius = 2.2f, center = Offset(dx, dy), alpha = alpha)
        }
    }
}

/**
 * One floating frosted-glass tile: a soft radial glow pulse behind the translucent rounded
 * square (replaces the SVG `icon-glow` drop-shadow filter), then the glass fill, rim stroke and
 * the glyph, translated to ([x], [y]) and rotated by [rot] around its own centre.
 */
private inline fun DrawScope.drawDeviceGlassIcon(
    x: Float,
    y: Float,
    rot: Float,
    glow: Float,
    wide: Boolean,
    alpha: Float,
    glyph: DrawScope.() -> Unit
) {
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xAAFFE8CC), 0.55f to Color(0x55FFE8CC), 1f to Color(0x00FFE8CC),
            center = Offset(x, y), radius = 44f
        ),
        radius = 44f, center = Offset(x, y), alpha = glow * alpha
    )
    val w = if (wide) 56f else 52f
    withTransform({
        translate(left = x, top = y)
        rotate(degrees = rot, pivot = Offset(x, y))
    }) {
        drawRoundRect(
            brush = if (wide) DeviceArt.glassBrushWide else DeviceArt.glassBrush,
            topLeft = Offset(-w / 2f, -26f), size = Size(w, 52f),
            cornerRadius = CornerRadius(14f), alpha = alpha
        )
        drawRoundRect(
            color = Color(0xFFFFF2E2), topLeft = Offset(-w / 2f, -26f), size = Size(w, 52f),
            cornerRadius = CornerRadius(14f), alpha = alpha, style = Stroke(width = 2f)
        )
        glyph()
    }
}

/**
 * v2.8.1 — back layer of the listening icon (app_icon_listening.svg): the 3 sound-wave arcs
 * on each side (inner → mid → outer) with their soft warm glow and the 4 floating sparkle
 * dots. Drawn BEHIND the dark head silhouette (exact SVG z-order). Each ring ripples outward
 * in sequence with a tiny radial swell to its own side; the sparkle dots twinkle out of phase.
 */
private fun DrawScope.drawListeningBack(p: ListeningFrame, alpha: Float) {
    // Left arcs — swell outward to the left.
    drawListeningRing(ListeningArt.leftInnerWave, -p.innerSwell, 7f, p.waveInnerAlpha * alpha)
    drawListeningRing(ListeningArt.leftMidWave, -p.midSwell, 6f, p.waveMidAlpha * alpha)
    drawListeningRing(ListeningArt.leftOuterWave, -p.outerSwell, 5f, p.waveOuterAlpha * alpha)
    // Right arcs — mirror, swell outward to the right.
    drawListeningRing(ListeningArt.rightInnerWave, p.innerSwell, 7f, p.waveInnerAlpha * alpha)
    drawListeningRing(ListeningArt.rightMidWave, p.midSwell, 6f, p.waveMidAlpha * alpha)
    drawListeningRing(ListeningArt.rightOuterWave, p.outerSwell, 5f, p.waveOuterAlpha * alpha)

    // 4 sparkle dots — twinkle softly out of phase with a tiny warm glow.
    drawListeningSparkle(ListeningArt.SPARKLE_TOP_L, 4.5f, p.sparkleTopL * alpha)
    drawListeningSparkle(ListeningArt.SPARKLE_TOP_R, 4.5f, p.sparkleTopR * alpha)
    drawListeningSparkle(ListeningArt.SPARKLE_SIDE_R, 3.5f, p.sparkleSideR * alpha)
    drawListeningSparkle(ListeningArt.SPARKLE_SIDE_L, 3.5f, p.sparkleSideL * alpha)
}

/** One sound-wave arc translated outward by [tx] with a soft warm glow under the gradient stroke. */
private fun DrawScope.drawListeningRing(path: Path, tx: Float, width: Float, alpha: Float) {
    withTransform({ translate(left = tx, top = 0f) }) {
        // Soft warm glow replacing the SVG wave-glow drop-shadow.
        drawPath(
            path = path, color = ListeningArt.WAVE_GLOW, alpha = 0.30f * alpha,
            style = Stroke(width = width + 9f, cap = StrokeCap.Round)
        )
        drawPath(
            path = path, brush = ListeningArt.waveBrush, alpha = alpha,
            style = Stroke(width = width, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawListeningSparkle(center: Offset, radius: Float, alpha: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xB3FFE8CC), 1f to Color(0x00FFE8CC), center = center, radius = 13f
        ),
        radius = 13f, center = center, alpha = 0.6f * alpha
    )
    drawCircle(color = ListeningArt.SPARKLE, radius = radius, center = center, alpha = alpha)
}

/**
 * v2.8.1 — front layer of the listening icon: the half-moon eyes looking softly forward with
 * an occasional blink, the warm attentive smile and both cupped hands opening slightly outward
 * (left hand to the left, right hand to the right) and bobbing gently with the rhythm.
 * Exact geometry of app_icon_listening.svg.
 */
private fun DrawScope.drawListeningFront(p: ListeningFrame, alpha: Float) {
    // Eyes — blink around the top eyelid line (y = 270), looking softly forward.
    withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = ListeningArt.LEFT_EYE_PIVOT) }) {
        drawPath(path = ListeningArt.leftEye, brush = ListeningArt.eyeBrush, alpha = alpha)
    }
    withTransform({ scale(scaleX = 1f, scaleY = p.eyeScaleY, pivot = ListeningArt.RIGHT_EYE_PIVOT) }) {
        drawPath(path = ListeningArt.rightEye, brush = ListeningArt.eyeBrush, alpha = alpha)
    }
    // Warm attentive smile — breathes in depth and width.
    withTransform({ scale(scaleX = p.smileScaleX, scaleY = 1f, pivot = ListeningArt.MOUTH_PIVOT) }) {
        drawPath(
            path = ListeningArt.smilePath(p.smileCurve), brush = ListeningArt.eyeBrush, alpha = alpha,
            style = Stroke(width = 17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    // Cupped hands — left opens outward to the left, right mirrors; both bob by handTy.
    withTransform({ translate(left = -p.handOpen, top = p.handTy) }) {
        drawPath(path = ListeningArt.leftHand, brush = ListeningArt.leftHandBrush, alpha = alpha)
        drawPath(
            path = ListeningArt.leftHandCrease, color = ListeningArt.creaseColor, alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
    withTransform({ translate(left = p.handOpen, top = p.handTy) }) {
        drawPath(path = ListeningArt.rightHand, brush = ListeningArt.rightHandBrush, alpha = alpha)
        drawPath(
            path = ListeningArt.rightHandCrease, color = ListeningArt.creaseColor, alpha = 0.45f * alpha,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the listening icon
 * (app_icon_listening.svg, v2.8.1): 3 sound-wave arcs per side (wave-grad #FFF7EE → #FFD4BC),
 * 4 sparkle dots (#FFF5EA), half-moon eyes & smile (eye-grad), and the symmetrical cupped
 * hands with their creases (hand-grad #3D1D19 → #24100E 45% → #160605, crease #6E433B).
 */
private object ListeningArt {
    // wave-grad: vertical #FFF7EE 0% → #FFD4BC 100% over the waves' y range 78..278.
    val waveBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFF7EE), 1f to Color(0xFFFFD4BC), startY = 78f, endY = 278f
    )
    val WAVE_GLOW = Color(0xFFFFE8CC)
    val SPARKLE = Color(0xFFFFF5EA)
    val creaseColor = Color(0xFF6E433B)

    // eye-grad: vertical #FFFFFF → #E2DADB over the eyes' y range 270..346.
    val eyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 270f, endY = 346f
    )

    /** Eyes scale around their top eyelid line (y = 270) and each eye's own centre x. */
    val LEFT_EYE_PIVOT = Offset(151f, 270f)
    val RIGHT_EYE_PIVOT = Offset(361f, 270f)
    /** Smile width pulse pivot. */
    val MOUTH_PIVOT = Offset(256f, 333f)

    // ---- exact SVG wave paths from app_icon_listening.svg ----
    val leftInnerWave: Path = Path().apply {
        moveTo(104f, 128f)
        cubicTo(76f, 164f, 68f, 206f, 78f, 248f)
    }
    val leftMidWave: Path = Path().apply {
        moveTo(74f, 102f)
        cubicTo(36f, 150f, 26f, 208f, 40f, 264f)
    }
    val leftOuterWave: Path = Path().apply {
        moveTo(46f, 78f)
        cubicTo(4f, 136f, -8f, 208f, 8f, 278f)
    }
    val rightInnerWave: Path = Path().apply {
        moveTo(408f, 128f)
        cubicTo(436f, 164f, 444f, 206f, 434f, 248f)
    }
    val rightMidWave: Path = Path().apply {
        moveTo(438f, 102f)
        cubicTo(476f, 150f, 486f, 208f, 472f, 264f)
    }
    val rightOuterWave: Path = Path().apply {
        moveTo(466f, 78f)
        cubicTo(508f, 136f, 520f, 208f, 504f, 278f)
    }

    // ---- exact SVG sparkle dots ----
    val SPARKLE_TOP_L = Offset(118f, 96f)
    val SPARKLE_TOP_R = Offset(394f, 96f)
    val SPARKLE_SIDE_R = Offset(446f, 218f)
    val SPARKLE_SIDE_L = Offset(66f, 218f)

    // ---- exact SVG half-moon eyes & smile ----
    val leftEye: Path = Path().apply {
        moveTo(88f, 286f)
        cubicTo(84f, 278f, 92f, 270f, 104f, 270f)
        lineTo(198f, 270f)
        cubicTo(210f, 270f, 218f, 278f, 214f, 288f)
        cubicTo(206f, 324f, 180f, 346f, 148f, 346f)
        cubicTo(118f, 346f, 94f, 320f, 88f, 286f)
        close()
    }
    val rightEye: Path = Path().apply {
        moveTo(298f, 288f)
        cubicTo(294f, 278f, 302f, 270f, 314f, 270f)
        lineTo(408f, 270f)
        cubicTo(420f, 270f, 428f, 278f, 424f, 286f)
        cubicTo(418f, 320f, 394f, 346f, 364f, 346f)
        cubicTo(332f, 346f, 306f, 324f, 298f, 288f)
        close()
    }
    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(236f, 333f)
        cubicTo(238f, 350f + curveOffset, 274f, 350f + curveOffset, 276f, 333f)
    }

    // ---- exact SVG cupped hands (symmetrical, opening slightly outward) ----
    val leftHand: Path = Path().apply {
        moveTo(16f, 408f)
        cubicTo(34f, 388f, 66f, 382f, 92f, 396f)
        cubicTo(114f, 408f, 126f, 436f, 118f, 468f)
        cubicTo(110f, 494f, 88f, 512f, 64f, 522f)
        lineTo(-6f, 522f)
        cubicTo(-4f, 476f, -2f, 428f, 16f, 408f)
        close()
    }
    val leftHandCrease: Path = Path().apply {
        moveTo(28f, 412f)
        cubicTo(48f, 394f, 78f, 392f, 98f, 408f)
    }
    val rightHand: Path = Path().apply {
        moveTo(496f, 408f)
        cubicTo(478f, 388f, 446f, 382f, 420f, 396f)
        cubicTo(398f, 408f, 386f, 436f, 394f, 468f)
        cubicTo(402f, 494f, 424f, 512f, 448f, 522f)
        lineTo(518f, 522f)
        cubicTo(516f, 476f, 514f, 428f, 496f, 408f)
        close()
    }
    val rightHandCrease: Path = Path().apply {
        moveTo(484f, 412f)
        cubicTo(464f, 394f, 434f, 392f, 414f, 408f)
    }

    // hand-grad: diagonal #3D1D19 0% → #24100E 45% → #160605 100% over each hand's own bbox.
    val leftHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(-6f, 382f), end = Offset(126f, 522f)
    )
    val rightHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(386f, 382f), end = Offset(518f, 522f)
    )
}

/**
 * Exact 512×512 viewBox geometry, gradients and brushes of the device icon
 * (app_icon_device.svg, v2.8.0): orbit arcs, screen glow, half-moon eyes & smile, hands,
 * smartphone backplate (camera island, lenses, flash, mic, Solar emblem), and the three
 * floating frosted-glass icons — Phone call, Message bubble, Calendar.
 *
 * The SVG elliptical orbit arcs (A 220 110 -8 … / A 190 90 -6 …) are converted to equivalent
 * cubic Béziers; `objectBoundingBox` gradients are mapped onto each element's own tight
 * bounding box in viewBox units. Drop-shadow filters are replaced by a flat radial glow.
 */
private object DeviceArt {
    val orbitColor = Color(0xFFFFE2CC)

    /** Arc 1: M 46 184 A 220 110 -8 0 1 466 196 (cubic conversion). */
    val orbitArc1: Path = Path().apply {
        moveTo(46f, 184f)
        cubicTo(85.56f, 127.22f, 198.25f, 86.03f, 305.62f, 89.09f)
        cubicTo(412.98f, 92.16f, 482.60f, 138.56f, 466f, 196f)
    }

    /** Arc 2: M 78 148 A 190 90 -6 0 1 434 164 (cubic conversion). */
    val orbitArc2: Path = Path().apply {
        moveTo(78f, 148f)
        cubicTo(119.19f, 107.82f, 208.71f, 81.91f, 293.21f, 85.71f)
        cubicTo(377.72f, 89.50f, 436.28f, 122.07f, 434f, 164f)
    }

    /** phone-glow: radial #FFF2E0 0.52 → #FFD4B8 0.18 (55%) → #FF6D4D 0, cx 256 cy 398 r 130. */
    val phoneGlowBrush: Brush = Brush.radialGradient(
        0f to Color(0x85FFF2E0), 0.55f to Color(0x2EFFD4B8), 1f to Color(0x00FF6D4D),
        center = Offset(256f, 398f), radius = 130f
    )

    /** Eyes scale around their top eyelid line (y = 252) and each eye's own centre x. */
    val LEFT_EYE_PIVOT = Offset(151f, 252f)
    val RIGHT_EYE_PIVOT = Offset(361f, 252f)
    /** Smile width pulse pivot. */
    val MOUTH_PIVOT = Offset(256f, 312f)

    // ---- exact SVG paths from app_icon_device.svg ----
    val leftEye: Path = Path().apply {
        moveTo(88f, 268f)
        cubicTo(84f, 260f, 92f, 252f, 104f, 252f)
        lineTo(198f, 252f)
        cubicTo(210f, 252f, 218f, 260f, 214f, 270f)
        cubicTo(206f, 306f, 180f, 328f, 148f, 328f)
        cubicTo(118f, 328f, 94f, 302f, 88f, 268f)
        close()
    }

    val rightEye: Path = Path().apply {
        moveTo(298f, 270f)
        cubicTo(294f, 260f, 302f, 252f, 314f, 252f)
        lineTo(408f, 252f)
        cubicTo(420f, 252f, 428f, 260f, 424f, 268f)
        cubicTo(418f, 302f, 394f, 328f, 364f, 328f)
        cubicTo(332f, 328f, 306f, 306f, 298f, 270f)
        close()
    }

    fun smilePath(curveOffset: Float): Path = Path().apply {
        moveTo(236f, 312f)
        cubicTo(238f, 329f + curveOffset, 274f, 329f + curveOffset, 276f, 312f)
    }

    /** Left hand behind the smartphone (holding it toward himself). */
    val leftHand: Path = Path().apply {
        moveTo(184f, 416f)
        cubicTo(198f, 408f, 222f, 414f, 228f, 432f)
        cubicTo(234f, 450f, 222f, 468f, 200f, 470f)
        cubicTo(180f, 472f, 168f, 456f, 168f, 438f)
        cubicTo(168f, 426f, 174f, 420f, 184f, 416f)
        close()
    }

    val leftHandCrease: Path = Path().apply {
        moveTo(188f, 422f)
        cubicTo(202f, 416f, 218f, 420f, 224f, 434f)
    }

    /** Right hand — exact mirror of the left hand. */
    val rightHand: Path = Path().apply {
        moveTo(328f, 416f)
        cubicTo(314f, 408f, 290f, 414f, 284f, 432f)
        cubicTo(278f, 450f, 290f, 468f, 312f, 470f)
        cubicTo(332f, 472f, 344f, 456f, 344f, 438f)
        cubicTo(344f, 426f, 338f, 420f, 328f, 416f)
        close()
    }

    val rightHandCrease: Path = Path().apply {
        moveTo(324f, 422f)
        cubicTo(310f, 416f, 294f, 420f, 288f, 434f)
    }

    /** Phone-call glyph (local coordinates of the upper-left glass tile). */
    val callGlyph: Path = Path().apply {
        moveTo(-10f, -12f)
        cubicTo(-6f, -16f, -2f, -12f, 0f, -8f)
        cubicTo(1f, -5f, -1f, -3f, -3f, -1f)
        cubicTo(-1f, 3f, 3f, 7f, 7f, 9f)
        cubicTo(9f, 7f, 11f, 5f, 14f, 6f)
        cubicTo(18f, 8f, 22f, 12f, 18f, 16f)
        cubicTo(14f, 20f, 6f, 18f, -4f, 8f)
        cubicTo(-14f, -2f, -16f, -10f, -10f, -12f)
        close()
    }

    /** Message-bubble glyph (local coordinates of the top-right glass tile). */
    val msgBubble: Path = Path().apply {
        moveTo(-14f, -12f)
        lineTo(14f, -12f)
        cubicTo(18f, -12f, 20f, -9f, 20f, -5f)
        lineTo(20f, 7f)
        cubicTo(20f, 11f, 18f, 14f, 14f, 14f)
        lineTo(4f, 14f)
        lineTo(-4f, 20f)
        lineTo(-4f, 14f)
        lineTo(-14f, 14f)
        cubicTo(-18f, 14f, -20f, 11f, -20f, 7f)
        lineTo(-20f, -5f)
        cubicTo(-20f, -9f, -18f, -12f, -14f, -12f)
        close()
    }

    /** Calendar body (30×27 rounded 5) — also used to clip the coral header band. */
    val calClip: Path = Path().apply {
        moveTo(-10f, -12f)
        lineTo(10f, -12f)
        quadraticTo(15f, -12f, 15f, -7f)
        lineTo(15f, 10f)
        quadraticTo(15f, 15f, 10f, 15f)
        lineTo(-10f, 15f)
        quadraticTo(-15f, 15f, -15f, 10f)
        lineTo(-15f, -7f)
        quadraticTo(-15f, -12f, -10f, -12f)
        close()
    }

    val CAL_DOT_X: List<Float> = listOf(-7f, 0f, 7f)
    val CAL_DOT_Y: List<Float> = listOf(3f, 10f)

    // ---- exact SVG gradients (objectBoundingBox → element tight bbox) ----
    val eyeBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFFFFF), 1f to Color(0xFFE2DADB), startY = 252f, endY = 328f
    )
    // hand-grad: diagonal #3D1D19 0% → #24100E 45% → #160605 100% per hand bbox (x 168..234 / 278..344, y 408..472).
    val leftHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(168f, 408f), end = Offset(234f, 472f)
    )
    val rightHandBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF3D1D19), 0.45f to Color(0xFF24100E), 1f to Color(0xFF160605),
        start = Offset(278f, 408f), end = Offset(344f, 472f)
    )
    // phone-back: diagonal #A6B0BA 0% → #76818C 50% → #4B545D 100% over the 80×132 backplate bbox.
    val phoneBackBrush: Brush = Brush.linearGradient(
        0f to Color(0xFFA6B0BA), 0.5f to Color(0xFF76818C), 1f to Color(0xFF4B545D),
        start = Offset(0f, 0f), end = Offset(80f, 132f)
    )
    // cam-bump: diagonal #5B6570 0% → #383F47 100% over the 32×32 island bbox.
    val camBumpBrush: Brush = Brush.linearGradient(
        0f to Color(0xFF5B6570), 1f to Color(0xFF383F47),
        start = Offset(9f, 9f), end = Offset(41f, 41f)
    )
    // glow-glass: diagonal #FFFFFF 0.48 → #FFF0E0 0.18 over the 52×52 / 56×52 glass tile.
    val glassBrush: Brush = Brush.linearGradient(
        0f to Color(0x7AFFFFFF), 1f to Color(0x2EFFF0E0),
        start = Offset(-26f, -26f), end = Offset(26f, 26f)
    )
    val glassBrushWide: Brush = Brush.linearGradient(
        0f to Color(0x7AFFFFFF), 1f to Color(0x2EFFF0E0),
        start = Offset(-28f, -26f), end = Offset(28f, 26f)
    )
}

/** Rounded tinted icon badge used as a leading visual on cards and rows. */
@Composable
fun SolarIconBadge(
    @DrawableRes icon: Int,
    size: Dp = 34.dp,
    iconSize: Dp = 17.dp,
    radius: Dp = 11.dp,
    tint: Color? = null,
    container: Color? = null
) {
    val pal = LocalPal.current
    Box(
        modifier = Modifier
            .size(size)
            .background(container ?: Color(pal.accentSoft), RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(icon, null, Modifier.size(iconSize), tint = tint ?: Color(pal.accent))
    }
}
