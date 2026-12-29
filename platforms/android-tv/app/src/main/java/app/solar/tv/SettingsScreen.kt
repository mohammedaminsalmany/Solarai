package app.solar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val s = ui.settings

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BasicText(
                text = stringResource(R.string.settings_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                text = "Solar for Android TV & Google TV 1.0.0",
                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // ---------- Left column: Voice & Sound ----------
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .background(SolarColors.Surface)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionLabel(stringResource(R.string.settings_voice))

                SettingsToggleRow(
                    tag = "settings_autoread",
                    title = stringResource(R.string.settings_autoread),
                    description = stringResource(R.string.settings_autoread_desc),
                    checked = s.autoRead
                ) { vm.setAutoRead(!s.autoRead) }

                SettingsToggleRow(
                    tag = "settings_sound",
                    title = stringResource(R.string.settings_sound),
                    description = stringResource(R.string.settings_sound_desc),
                    checked = s.soundFeedback
                ) { vm.setSoundFeedback(!s.soundFeedback) }
            }

            // ---------- Right column: Data + About Solar (English-only; no picker rows) ----------
            Column(
                modifier = Modifier.weight(1f).fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(SolarColors.Surface)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionLabel(stringResource(R.string.settings_data))

                    TvFocusable(
                        tag = "settings_clear",
                        onClick = { vm.clearChats() },
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                        shape = RoundedCornerShape(16.dp),
                        backgroundColor = SolarColors.SurfaceHigh,
                        focusedBackgroundColor = SolarColors.SurfaceFocus,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        content = { focused ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                IconImage(R.drawable.solar_trash_bin_minimalistic_linear, 22.dp, if (focused) SolarColors.Coral else SolarColors.Muted)
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        text = stringResource(R.string.settings_clear_chats),
                                        style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    )
                                    BasicText(
                                        text = stringResource(R.string.settings_clear_chats_desc),
                                        style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp)
                                    )
                                }
                            }
                        }
                    )

                    if (ui.clearedNotice) {
                        BasicText(
                            text = stringResource(R.string.settings_cleared),
                            style = TextStyle(color = SolarColors.Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(SolarColors.Surface)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SectionLabel(stringResource(R.string.settings_about))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SolarEmblem(size = 56.dp, state = SolarState.IDLE, animateEyes = true, animateSmile = false)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            BasicText(
                                text = stringResource(R.string.settings_about_title),
                                style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            )
                            BasicText(
                                text = stringResource(R.string.settings_about_body),
                                style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                            )
                            BasicText(
                                text = stringResource(R.string.settings_about_powered),
                                style = TextStyle(color = SolarColors.Coral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    tag: String,
    title: String,
    description: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    TvFocusable(
        tag = tag,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(78.dp),
        shape = RoundedCornerShape(16.dp),
        backgroundColor = SolarColors.SurfaceHigh,
        focusedBackgroundColor = SolarColors.SurfaceFocus,
        contentPadding = PaddingValues(horizontal = 16.dp),
        content = { _ ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        text = title,
                        style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    )
                    BasicText(
                        text = description,
                        style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp, lineHeight = 15.sp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                SolarPillSwitch(checked = checked)
            }
        }
    )
}
