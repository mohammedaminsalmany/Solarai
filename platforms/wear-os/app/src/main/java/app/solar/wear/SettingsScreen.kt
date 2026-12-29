package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.wear.compose.material.LocalContentColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleButton

@Composable
fun SettingsScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    var cleared by remember { mutableStateOf(false) }

    WearScreen {
        item {
            Text(
                text = stringResource(R.string.settings_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text
            )
        }
        item {
            ToggleRow(
                title = stringResource(R.string.settings_haptics),
                desc = stringResource(R.string.settings_haptics_desc),
                checked = ui.settings.haptics,
                onChange = { vm.setHaptics(it) }
            )
        }
        item {
            ToggleRow(
                title = stringResource(R.string.settings_autoread),
                desc = stringResource(R.string.settings_autoread_desc),
                checked = ui.settings.autoRead,
                onChange = { vm.setAutoRead(it) }
            )
        }
        item { SectionLabel(stringResource(R.string.settings_data)) }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SolarColors.Surface)
                    .clickable {
                        vm.clearChats()
                        cleared = true
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                    Text(
                        text = stringResource(R.string.settings_clear_chats),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SolarColors.Text,
                        textAlign = TextAlign.Start
                    )
                    Text(
                        text = if (cleared) stringResource(R.string.settings_cleared) else stringResource(R.string.settings_clear_chats_desc),
                        fontSize = 9.5.sp,
                        color = if (cleared) SolarColors.Green else SolarColors.Muted,
                        textAlign = TextAlign.Start
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.solar_trash_bin_minimalistic_linear),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = SolarColors.Red
                )
            }
        }
        item { SectionLabel(stringResource(R.string.settings_about)) }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SolarColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SolarFaceEmblem(size = 34.dp, animateEyes = false)
                Spacer(Modifier.height(5.dp))
                Text(
                    text = stringResource(R.string.settings_about),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SolarColors.Text
                )
                Text(
                    text = stringResource(R.string.settings_about_body),
                    fontSize = 10.5.sp,
                    color = SolarColors.Text,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.settings_about_desc),
                    fontSize = 9.5.sp,
                    color = SolarColors.Muted,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text,
                textAlign = TextAlign.Start
            )
            Text(
                text = desc,
                fontSize = 9.5.sp,
                lineHeight = 12.sp,
                color = SolarColors.Muted,
                textAlign = TextAlign.Start
            )
        }
        ToggleButton(checked = checked, onCheckedChange = onChange) {
            Icon(
                painter = painterResource(if (checked) R.drawable.solar_check_linear else R.drawable.solar_close_linear),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = LocalContentColor.current
            )
        }
    }
}
