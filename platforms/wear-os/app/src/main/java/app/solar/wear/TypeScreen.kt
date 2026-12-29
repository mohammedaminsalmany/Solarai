package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.navigation.NavHostController
import kotlinx.coroutines.delay

@Composable
fun TypeScreen(nav: NavHostController, vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val mode = ui.typeMode
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    val title = when (mode) {
        TypeMode.CHAT -> stringResource(R.string.type_title)
        TypeMode.TASK -> stringResource(R.string.tasks_new_title)
        TypeMode.CITY -> stringResource(R.string.weather_change_city)
    }
    val placeholder = when (mode) {
        TypeMode.CHAT -> stringResource(R.string.type_placeholder)
        TypeMode.TASK -> "What needs doing?"
        TypeMode.CITY -> "City name"
    }

    LaunchedEffect(Unit) {
        delay(250)
        try { focus.requestFocus() } catch (_: Exception) {}
    }

    val submit: () -> Unit = {
        val t = text.trim()
        if (t.isNotEmpty()) {
            when (mode) {
                TypeMode.CHAT -> {
                    vm.startNewChat()
                    vm.sendMessage(t)
                    nav.navigate("chat") {
                        popUpTo("home")
                        launchSingleTop = true
                    }
                }
                TypeMode.TASK -> {
                    vm.addTask(t)
                    nav.popBackStack()
                }
                TypeMode.CITY -> {
                    vm.setCity(t)
                    nav.popBackStack()
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(SolarColors.Bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(top = 34.dp, bottom = 28.dp, start = 20.dp, end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(text = title, fontSize = 11.sp, color = SolarColors.Muted, letterSpacing = 0.8.sp)
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = text,
                onValueChange = { text = it.take(600) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = TextStyle(
                    color = SolarColors.Text,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Start,
                    textDirection = TextDirection.ContentOrLtr
                ),
                cursorBrush = SolidColor(SolarColors.Coral),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                decorationBox = { inner ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .background(SolarColors.Surface, RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        if (text.isEmpty()) {
                            Text(text = placeholder, fontSize = 13.sp, color = SolarColors.Muted)
                        }
                        inner()
                    }
                }
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { submit() },
                enabled = text.isNotBlank(),
                modifier = Modifier.width(124.dp).height(48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = SolarColors.Coral,
                    contentColor = SolarColors.OnCoral,
                    disabledBackgroundColor = SolarColors.SurfaceHigh,
                    disabledContentColor = SolarColors.Muted
                )
            ) {
                Text(
                    text = stringResource(R.string.action_send),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (text.isNotBlank()) SolarColors.OnCoral else SolarColors.Muted
                )
            }
        }
        TimeText(modifier = Modifier.align(Alignment.TopCenter))
    }
}
