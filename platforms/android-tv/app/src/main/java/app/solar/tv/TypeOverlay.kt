package app.solar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Type entry overlay — used for Chat prompts, new tasks, and changing the Weather city. */
@Composable
fun TypeOverlay(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    var text by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val memory = LocalTvFocusMemory.current
    val keyboard = LocalSoftwareKeyboardController.current

    val titleRes = when (ui.typeMode) {
        TypeMode.CHAT -> R.string.type_title
        TypeMode.TASK -> R.string.type_task_title
        TypeMode.CITY -> R.string.type_city_title
    }
    val placeholderRes = when (ui.typeMode) {
        TypeMode.CHAT -> R.string.type_placeholder
        TypeMode.TASK -> R.string.type_task_placeholder
        TypeMode.CITY -> R.string.type_city_placeholder
    }

    DisposableEffect("type_field") {
        memory.register("type_field", requester)
        onDispose { memory.unregister("type_field") }
    }
    LaunchedEffect(Unit) {
        delay(120)
        try {
            requester.requestFocus()
            keyboard?.show()
        } catch (_: Exception) {}
    }

    val submit: () -> Unit = {
        if (text.isNotBlank()) {
            vm.submitInput(text)
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(SolarColors.Scrim),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(700.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(SolarColors.Surface)
                .padding(horizontal = 36.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BasicText(
                text = stringResource(titleRes),
                style = TextStyle(color = SolarColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SolarColors.SurfaceHigh)
                    .border(
                        width = if (focused) 2.5.dp else 1.dp,
                        color = if (focused) SolarColors.Coral else SolarColors.Outline,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(400) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(requester)
                        .onFocusChanged { st ->
                            focused = st.isFocused
                            if (st.isFocused) {
                                memory.onFocused("type_field")
                                keyboard?.show()
                            }
                        },
                    singleLine = true,
                    textStyle = TextStyle(color = SolarColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(SolarColors.Coral),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            BasicText(
                                text = stringResource(placeholderRes),
                                style = TextStyle(color = SolarColors.Dim, fontSize = 22.sp, fontWeight = FontWeight.Normal)
                            )
                        }
                        inner()
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvChip(
                    tag = "type_cancel",
                    label = stringResource(R.string.action_cancel),
                    iconRes = R.drawable.solar_close_linear,
                    height = 52.dp,
                    fontSize = 17.sp
                ) { vm.closeType() }
                TvChip(
                    tag = "type_send",
                    label = stringResource(R.string.action_send),
                    iconRes = R.drawable.solar_check_linear,
                    primary = true,
                    height = 52.dp,
                    fontSize = 17.sp
                ) { submit() }
            }
        }
    }
}
