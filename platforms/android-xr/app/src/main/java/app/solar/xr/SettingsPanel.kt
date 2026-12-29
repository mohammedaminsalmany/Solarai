package app.solar.xr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Center SpatialPanel tab: Settings — Voice & Sound, Data, About Solar (English-only, no pickers). */
@Composable
fun SettingsPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val s = ui.settings

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.settings_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                text = stringResource(R.string.settings_about_title),
                style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
            )
        }

        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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

            Spacer(Modifier.height(2.dp))
            SectionLabel(stringResource(R.string.settings_data))

            SpatialFocusable(
                tag = "settings_clear",
                onClick = { vm.clearChats() },
                modifier = Modifier.fillMaxWidth().height(72.dp),
                shape = RoundedCornerShape(18.dp),
                backgroundColor = SolarColors.GlassHigh,
                focusedBackgroundColor = SolarColors.GlassFocus,
                contentPadding = PaddingValues(horizontal = 16.dp),
                content = { active ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IconImage(R.drawable.solar_trash_bin_minimalistic_linear, 22.dp, if (active) SolarColors.Coral else SolarColors.Muted)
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

            Spacer(Modifier.height(2.dp))
            SectionLabel(stringResource(R.string.settings_about))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSurface(RoundedCornerShape(18.dp), SolarColors.GlassHigh, elevation = 4.dp)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SolarEmblem(size = 54.dp, state = SolarState.IDLE, animateEyes = true, animateSmile = false)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(
                        text = stringResource(R.string.settings_about_title),
                        style = TextStyle(color = SolarColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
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

@Composable
private fun SettingsToggleRow(
    tag: String,
    title: String,
    description: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    SpatialFocusable(
        tag = tag,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(72.dp),
        shape = RoundedCornerShape(18.dp),
        backgroundColor = SolarColors.GlassHigh,
        focusedBackgroundColor = SolarColors.GlassFocus,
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
