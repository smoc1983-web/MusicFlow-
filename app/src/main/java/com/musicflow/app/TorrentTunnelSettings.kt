package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun TorrentTunnelSettings() {
    val state by TorrentTunnel.status.collectAsState()
    val vpn by TorrentTunnel.systemVpn.collectAsState()
    val enabled = state != "off"
    var endpoint by remember { mutableStateOf(TorrentTunnel.address) }
    var login by remember { mutableStateOf(TorrentTunnel.login) }
    var pin by remember { mutableStateOf(TorrentTunnel.fingerprint) }
    var password by remember { mutableStateOf("") }
    val label = when (state) {
        "off" -> "Выключен"
        "connecting", "switching" -> "Подключение"
        "connected" -> "Подключён"
        else -> "Ошибка"
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("VPN для торрентов", style = MaterialTheme.typography.titleMedium)
                Text(label, color = if (label == "Ошибка") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            Switch(checked = enabled, enabled = state != "switching",
                modifier = Modifier.semantics { contentDescription = "VPN для торрентов" },
                onCheckedChange = {
                    password = ""
                    TorrentTunnel.change(it, endpoint, login, pin = pin)
                })
        }
        Text(if (enabled) "Зашифрованный SSH-туннель только для торрентов. При разрыве прямого подключения не будет."
            else "Торренты используют обычную сеть Android. Для отдельного туннеля нужен свой SSH-сервер с пересылкой TCP.")
        Text((if (vpn) "Обнаружен системный VPN. " else "") +
            "Если INCY направляет весь MusicFlow через VPN, этот переключатель не выведет «Музыку» и «Кино» из туннеля. Для раздельной работы исключите MusicFlow в INCY, если он это позволяет, или отключите системный VPN.",
            style = MaterialTheme.typography.bodySmall)
        Text("Смена режима останавливает торрент-плеер и текущую загрузку. Запустите их заново.",
            style = MaterialTheme.typography.bodySmall)
        if (enabled) {
            routeReason(state)?.let { Text("Торренты остановлены. $it", color = MaterialTheme.colorScheme.error) }
            if (state != "connected" && state != "connecting" && state != "switching") {
                OutlinedTextField(endpoint, { endpoint = it }, singleLine = true,
                    label = { Text("IP и порт SSH") }, placeholder = { Text("192.0.2.1:22") })
                OutlinedTextField(login, { login = it }, singleLine = true, label = { Text("Логин SSH") })
                OutlinedTextField(pin, { pin = it }, singleLine = true, label = { Text("Ключ сервера SHA256:…") })
                OutlinedTextField(password, { password = it }, singleLine = true, label = { Text("Пароль SSH") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation())
                Text("Сверьте отпечаток SHA256 у владельца сервера. Пароль на диск не сохраняется. После перезапуска потребуется повторный вход.",
                    style = MaterialTheme.typography.bodySmall)
                Button(enabled = password.isNotEmpty(), onClick = {
                    TorrentTunnel.change(true, endpoint, login, password, pin)
                    password = ""
                }) { Text("Подключить") }
            }
            Text("Только исходящий TCP и HTTP(S)-трекеры. Без UDP, DHT, uTP, PEX, веб-сидов и входящих соединений. Часть раздач будет недоступна.",
                style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
    }
}
