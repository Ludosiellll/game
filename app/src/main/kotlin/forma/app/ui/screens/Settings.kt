package forma.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.BuildConfig
import forma.app.data.Settings
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.LocalSettings
import forma.app.ui.components.Hairline
import forma.app.ui.components.Section
import forma.app.ui.components.TopBar
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.Looks
import forma.app.ui.theme.T
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val s = LocalSettings.current
    val scope = rememberCoroutineScope()
    fun save(f: (Settings) -> Settings) = scope.launch { repo.updateSettings(f) }
    ScrollScreen {
        TopBar("Оформление и звук", onBack = { nav.back() })
        Section("Стиль", gap = 0.dp) { Looks.all.forEachIndexed { i, look ->
            if (i > 0) Hairline()
            val sel = look.id == s.look
            Row(
                Modifier.fillMaxWidth().selectable(selected = sel, role = Role.RadioButton) { save { it.copy(look = look.id) } }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                    listOf(look.palette.bg, look.palette.accent, look.palette.endurance).forEach { c ->
                        Box(Modifier.size(28.dp).clip(CircleShape).background(c).border(1.dp, F.c.line, CircleShape))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(look.name, style = T.body(16.sp, FontWeight.SemiBold))
                    Text(look.note, style = T.secondary(14.sp))
                }
                if (sel) Icon(Ic.check, null, tint = F.c.accent, modifier = Modifier.size(20.dp))
            }
        } }
        Section("Тренировка", gap = 0.dp) {
            Toggle("Таймер отдыха", "Включается сам после каждого подхода", s.autoRest) { v -> save { it.copy(autoRest = v) } }
            Hairline()
            Toggle("Не гасить экран", "Во время тренировки в зале и пробежки", s.keepScreenOn) { v -> save { it.copy(keepScreenOn = v) } }
            Hairline()
            Toggle("Голосовые подсказки", "На пробежке: отрезки, километры, финиш", s.voice) { v -> save { it.copy(voice = v) } }
            Hairline()
            Toggle("Звуковые сигналы", "Обратный отсчёт 3-2-1, конец отдыха", s.beeps) { v -> save { it.copy(beeps = v) } }
            Hairline()
            Toggle("Вибрация", "Смена отрезка и конец отдыха", s.vibration) { v -> save { it.copy(vibration = v) } }
            Hairline()
            Toggle("GPS по умолчанию", "На улице дистанция и темп считаются по GPS", s.gps) { v -> save { it.copy(gps = v) } }
            Hairline()
            Toggle("Автопауза на остановках", "На светофоре время само встаёт на паузу. Только на улице, в лёгком, длинном и свободном беге", s.autoPause) { v -> save { it.copy(autoPause = v) } }
        }
        Section("Данные", gap = 0.dp) {
            forma.app.ui.components.ListRow(
                "Облако и копия", "Сохранить всё в файл, восстановить, аккаунт", icon = forma.app.ui.theme.Ic.cloud, iconTint = F.c.accent,
            ) { nav.push(forma.app.ui.Screen.Cloud) }
        }
        ReportCard()
        Text("Splity, сборка ${BuildConfig.VERSION_CODE}. Шрифты Golos Text, Inter, Manrope, Onest, Rubik, JetBrains Mono и Sofia Sans Extra Condensed по лицензии SIL OFL.", style = T.secondary(13.sp))
    }
}

@Composable
fun Toggle(title: String, subtitle: String, value: Boolean, onChange: (Boolean) -> Unit) {
    // The whole line switches, not the switch alone.
    Row(
        Modifier.fillMaxWidth().toggleable(value = value, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body(16.sp, FontWeight.SemiBold))
            Text(subtitle, style = T.secondary(14.sp))
        }
        Switch(value, null, colors = SwitchDefaults.colors(checkedTrackColor = F.c.accent, checkedThumbColor = F.c.onAccent, uncheckedTrackColor = F.c.surface2, uncheckedBorderColor = F.c.line))
    }
}
