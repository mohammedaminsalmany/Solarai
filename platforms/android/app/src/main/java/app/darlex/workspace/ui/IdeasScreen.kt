package app.darlex.workspace.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.IdeaPrompt
import app.darlex.workspace.IdeasCatalog
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent

/**
 * Solar 3.2.0 — Tab 3, the Ideas hub: curated one-tap prompts grouped in six sections
 * (Daily Starters, Research & News, Writing & Editing, Code & Tech, Planning & Productivity,
 * Creative & Fun) with a Pinned section for favorites saved in `darlex_data.json`.
 * Tapping any idea jumps straight to the Chat tab and sends its prompt in a fresh chat.
 *
 * Solar 3.3.0 — motion: prompt cards enter with a staggered rise + fade, the bookmark pin
 * answers with a bouncy spring scale pop (and the icon colour cross-fades to the accent), and
 * cards / rows glide when a pinned idea moves between the Pinned section and its category
 * (`animateItem`). Pressing any card or pin gives a tactile press-scale. All motion snaps when
 * system animations are off. Solar 3.3.3 — the header pose is completely still (no float) and
 * the list scrolls underneath a floating foggy header.
 */
@Composable
fun IdeasScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val tabInset = LocalTabBarInset.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val favorites = ui.store.favoriteIdeas
    val pinned = remember(favorites) { IdeasCatalog.favoriteIdeas(favorites) }

    // v3.3.3 — the Ideas list fills the whole canvas and scrolls underneath a floating foggy
    // header (solid pal.bg behind the title row + 28 dp top-down fog fade); the Solar thinking
    // pose stays completely still (no float modifier).
    FoggyHeaderPage(
        modifier = Modifier.fillMaxSize(),
        initialHeaderHeight = statusTop + 70.dp,
        header = {
            // ---- Header: "Ideas" + Solar thinking pose ----
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 2.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Ideas", color = Color(pal.text), fontSize = fsp(25f), fontWeight = FontWeight.Bold)
                    Text("One tap starts a conversation with Solar", color = Color(pal.textMuted), fontSize = fsp(12.2f))
                }
                SolarPoseImage(
                    pose = SolarPose.THINK,
                    size = 58.dp,
                    contentDescription = "Solar thinking"
                )
            }
        }
    ) { topInset ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = topInset + 6.dp, bottom = navBottom + tabInset + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (pinned.isNotEmpty()) {
                item(key = "pinned-header") {
                    SectionHeader(title = "Pinned", tagline = "Your saved ideas")
                }
                itemsIndexed(pinned, key = { _, idea -> "pin-" + idea.id }) { index, idea ->
                    IdeaCard(
                        idea = idea,
                        pinned = true,
                        modifier = Modifier.animateItem().staggeredAppear(index),
                        onTap = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.startPromptInChat(idea.text) },
                        onPin = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.toggleIdeaFavorite(idea.id) }
                    )
                }
            }
            for (section in IdeasCatalog.sections) {
                item(key = "header-" + section.title) {
                    SectionHeader(title = section.title, tagline = section.tagline)
                }
                itemsIndexed(section.ideas, key = { _, idea -> idea.id }) { index, idea ->
                    IdeaCard(
                        idea = idea,
                        pinned = idea.id in favorites,
                        modifier = Modifier.animateItem().staggeredAppear(index + 1),
                        onTap = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.startPromptInChat(idea.text) },
                        onPin = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); vm.toggleIdeaFavorite(idea.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, tagline: String) {
    val pal = LocalPal.current
    Column(modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 2.dp)) {
        Text(title, color = Color(pal.text), fontSize = fsp(15.5f), fontWeight = FontWeight.Bold)
        Text(tagline, color = Color(pal.textMuted), fontSize = fsp(11.8f))
    }
}

@Composable
private fun IdeaCard(
    idea: IdeaPrompt,
    pinned: Boolean,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
    onPin: () -> Unit
) {
    val pal = LocalPal.current
    val reduceMotion = LocalReduceMotion.current
    val cardInteraction = remember(idea.id) { MutableInteractionSource() }
    val pinInteraction = remember(idea.id) { MutableInteractionSource() }
    // v3.3.0 — bouncy scale pop on the bookmark pin toggle (1.0 → 1.35 → 1.0 on pin, a small dip
    // on unpin). Skipped on first composition so pinned cards don't pop when the tab opens.
    val pinScale = remember(idea.id) { Animatable(1f) }
    var firstPinComposition by remember(idea.id) { mutableStateOf(true) }
    LaunchedEffect(pinned) {
        if (firstPinComposition) {
            firstPinComposition = false
            return@LaunchedEffect
        }
        if (reduceMotion) {
            pinScale.snapTo(1f)
            return@LaunchedEffect
        }
        try {
            if (pinned) {
                pinScale.animateTo(1.35f, animationSpec = tween(120))
                pinScale.animateTo(1f, animationSpec = SolarMotion.BouncySpring)
            } else {
                pinScale.animateTo(0.82f, animationSpec = tween(90))
                pinScale.animateTo(1f, animationSpec = SolarMotion.SnappySpring)
            }
        } catch (_: Throwable) {
            try { pinScale.snapTo(1f) } catch (_: Throwable) {}
        }
    }
    val pinTint by animateColorAsState(
        targetValue = if (pinned) Color(pal.accent) else Color(pal.textMuted),
        animationSpec = tween(SolarMotion.FADE_MS),
        label = "ideaPinTint"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .pressScale(0.985f)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(pal.bgElevated))
            .clickable(interactionSource = cardInteraction, indication = null, onClickLabel = "Send ${idea.title} to Solar") { onTap() }
            .padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(pal.accentSoft)),
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(DarlexIcons.Prompts, null, Modifier.size(17.dp), tint = Color(pal.accent))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                idea.title,
                color = Color(pal.text),
                fontSize = fsp(14.2f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                idea.text,
                color = Color(pal.textMuted),
                fontSize = fsp(11.8f),
                lineHeight = fsp(15.8f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .pressScale(0.85f)
                .clip(RoundedCornerShape(50))
                .graphicsLayer {
                    scaleX = pinScale.value
                    scaleY = pinScale.value
                }
                .clickable(interactionSource = pinInteraction, indication = null, onClickLabel = if (pinned) "Unpin idea" else "Pin idea") { onPin() },
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(
                if (pinned) DarlexIcons.BookmarkBold else DarlexIcons.Bookmark,
                if (pinned) "Unpin idea" else "Pin idea",
                Modifier.size(17.dp),
                tint = pinTint
            )
        }
    }
}
