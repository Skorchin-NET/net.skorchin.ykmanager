package net.skorchin.ykmanager.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.skorchin.ykmanager.yubi.AppViewModel
import net.skorchin.ykmanager.yubi.ExportFile
import net.skorchin.ykmanager.yubi.Link
import net.skorchin.ykmanager.yubi.Screen
import kotlinx.coroutines.launch

fun copyToClipboard(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(sensitiveClip(label, value))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

/** A clip flagged as sensitive so Android 13+ hides it in the clipboard preview. */
fun sensitiveClip(label: String, value: String): ClipData = ClipData.newPlainText(label, value).apply {
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
}

private fun Screen.icon(): ImageVector = when (this) {
    Screen.HOME -> Icons.Filled.Home
    Screen.ACCOUNTS -> Icons.Filled.Password
    Screen.PASSKEYS -> Icons.Filled.Fingerprint
    Screen.CERTIFICATES -> Icons.Filled.Badge
    Screen.SLOTS -> Icons.Filled.Key
    Screen.OPENPGP -> Icons.Filled.Lock
    Screen.HSMAUTH -> Icons.Filled.Dns
    Screen.APPLICATIONS -> Icons.Filled.Apps
    Screen.RECIPES -> Icons.AutoMirrored.Filled.PlaylistAddCheck
    Screen.FINGERPRINTS -> Icons.Filled.Fingerprint
    Screen.INVENTORY -> Icons.AutoMirrored.Filled.ListAlt
    Screen.SETTINGS -> Icons.Filled.Settings
    Screen.TROUBLESHOOTING -> Icons.AutoMirrored.Filled.Help
    Screen.ABOUT -> Icons.Filled.Info
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: AppViewModel) {
    val core = vm.core
    val context = LocalContext.current
    val screen by vm.screen.collectAsStateWithLifecycle()
    val busy by core.busy.collectAsStateWithLifecycle()
    val link by core.link.collectAsStateWithLifecycle()
    val keyInfo by core.keyInfo.collectAsStateWithLifecycle()
    val message by core.message.collectAsStateWithLifecycle()
    val tapPrompt by core.tapPrompt.collectAsStateWithLifecycle()
    val touchPrompt by core.touchPrompt.collectAsStateWithLifecycle()
    val dialog by core.dialog.collectAsStateWithLifecycle()
    val export by core.export.collectAsStateWithLifecycle()

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var accepted by remember { mutableStateOf(termsAccepted(context)) }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        snackbar.showSnackbar(m.text, withDismissAction = true,
            duration = if (m.isError) SnackbarDuration.Long else SnackbarDuration.Short)
        core.clearMessage()
    }

    // Save exported files (certificates, CSRs) with the system file picker.
    var pendingExport by remember { mutableStateOf<ExportFile?>(null) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = pendingExport
        pendingExport = null
        if (uri != null && f != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(f.bytes) }
            }.onSuccess { core.toast("Saved ${f.suggestedName}") }
                .onFailure { core.error("Could not save: ${it.message}") }
        }
    }
    LaunchedEffect(export) {
        val f = export ?: return@LaunchedEffect
        core.clearExport()
        pendingExport = f
        saver.launch(f.suggestedName)
    }

    // Back: close the menu if it's open, otherwise go to Home from any other screen, and on Home
    // ask before leaving the app instead of closing it straight away.
    var confirmExit by remember { mutableStateOf(false) }
    BackHandler {
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            screen != Screen.HOME -> vm.navigate(Screen.HOME)
            else -> confirmExit = true
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    androidx.compose.foundation.layout.Row(
                        Modifier.padding(start = 24.dp, top = 24.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FobHelmBadge(40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("FobHelm", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        keyInfo?.let { k -> k.name + (k.version?.let { " · $it" } ?: "") }
                            ?: "No key connected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp, bottom = 12.dp),
                    )
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    // Everyday screens first, then advanced ones, then the app's own pages. Screens the
                    // connected key doesn't support stay listed, greyed out with the reason.
                    var lastGroup: net.skorchin.ykmanager.yubi.ScreenGroup? = null
                    Screen.entries.forEach { s ->
                        if (lastGroup != null && s.group != lastGroup) {
                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            if (s.group == net.skorchin.ykmanager.yubi.ScreenGroup.ADVANCED) {
                                Text("Advanced", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 28.dp, bottom = 4.dp))
                            }
                        }
                        lastGroup = s.group
                        val reason = s.unavailableReason(keyInfo)
                        val dim = if (reason != null) Modifier.alpha(0.45f) else Modifier
                        NavigationDrawerItem(
                            label = {
                                Column {
                                    Text(s.title)
                                    (reason ?: s.subtitle)?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            },
                            icon = { Icon(s.icon(), contentDescription = null) },
                            selected = s == screen,
                            onClick = {
                                if (reason != null) {
                                    core.toast("${s.title}: ${reason.lowercase()} (${keyInfo?.name ?: "this key"})")
                                } else {
                                    vm.navigate(s)
                                    scope.launch { drawer.close() }
                                }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).then(dim),
                        )
                    }
                }
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(screen.title) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu")
                        }
                    },
                    actions = {
                        IconButton(onClick = { core.refreshNow() }, enabled = !busy) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                        }
                    },
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
            ConnectionStrip(keyInfo, link, busy)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (screen) {
                    Screen.HOME -> HomeScreen(vm)
                    Screen.ACCOUNTS -> AccountsScreen(vm)
                    Screen.PASSKEYS -> PasskeysScreen(vm)
                    Screen.CERTIFICATES -> CertificatesScreen(vm)
                    Screen.SLOTS -> SlotsScreen(vm)
                    Screen.OPENPGP -> OpenPgpScreen(vm)
                    Screen.HSMAUTH -> HsmAuthScreen(vm)
                    Screen.APPLICATIONS -> ApplicationsScreen(vm)
                    Screen.RECIPES -> RecipesScreen(vm)
                    Screen.FINGERPRINTS -> FingerprintsScreen(vm)
                    Screen.INVENTORY -> InventoryScreen(vm)
                    Screen.SETTINGS -> SettingsScreen(vm)
                    Screen.TROUBLESHOOTING -> TroubleshootingScreen(vm)
                    Screen.ABOUT -> LegalScreen()
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
            }
        }
    }

    if (!accepted) {
        TermsGate(
            onAccepted = { acceptTerms(context); accepted = true },
            onDeclined = { (context as? Activity)?.finish() },
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Exit FobHelm?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    (context as? Activity)?.finish()
                }) { Text("Exit") }
            },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Cancel") } },
        )
    }

    tapPrompt?.let { what -> TapSheet(vm, what) }
    if (touchPrompt) {
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(40.dp)) },
            title = { Text("Touch your key") },
            text = { Text("Touch the gold contact on your key when it blinks.") },
            confirmButton = {},
        )
    }

    dialog?.let { d ->
        AlertDialog(
            onDismissRequest = { core.clearDialog() },
            title = { Text(d.title) },
            text = {
                SelectionContainer {
                    Text(d.body, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { TextButton(onClick = { core.clearDialog() }) { Text("Done") } },
            dismissButton = d.copyValue?.let { v ->
                { TextButton(onClick = { copyToClipboard(context, d.title, v) }) { Text("Copy") } }
            },
        )
    }
}

@Composable
fun TransportRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label); Text(value)
    }
}

/** Always-visible line under the title: which key, how it is connected, and whether it is ready. */
@Composable
private fun ConnectionStrip(keyInfo: net.skorchin.ykmanager.yubi.KeyInfo?, link: Link, busy: Boolean) {
    val connected = keyInfo != null && link != Link.NONE
    val bg = if (connected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (connected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val text = when {
        keyInfo == null -> "No key · plug it in, or hold it to the back of the phone"
        else -> buildString {
            append(keyInfo.name)
            keyInfo.serial?.let { append(" · $it") }
            append(when (link) { Link.USB -> " · USB"; Link.NFC -> " · NFC"; Link.NONE -> " · last read" })
            append(if (busy) " · working…" else if (connected) " · ready" else "")
        }
    }
    androidx.compose.material3.Surface(color = bg, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (link) { Link.USB -> Icons.Filled.Usb; Link.NFC -> Icons.Filled.Nfc; Link.NONE -> Icons.Filled.Key },
                contentDescription = null, tint = fg, modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** Bottom sheet asking for an NFC tap (or a re-insert), with the reason and a way back to USB. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TapSheet(vm: AppViewModel, what: String) {
    val core = vm.core
    val reinsert = what.startsWith("Unplug")
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = { core.cancelPrompt() }) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(if (reinsert) Icons.Filled.Usb else Icons.Filled.Nfc, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text(if (reinsert) "Re-insert your key" else "Hold your key to the phone",
                style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(what, style = MaterialTheme.typography.bodyMedium)
            if (!reinsert) {
                Spacer(Modifier.height(8.dp))
                Hint("Hold it flat against the middle of the back of the phone, near the camera on most phones, until it is read. Remove a thick or metal case if nothing happens.")
            }
            Spacer(Modifier.height(16.dp))
            Row {
                androidx.compose.material3.OutlinedButton(onClick = { core.cancelPrompt() }) { Text("Cancel") }
                if (!reinsert && core.usbKeyPresent) {
                    Spacer(Modifier.width(12.dp))
                    androidx.compose.material3.Button(onClick = { core.retryOnUsb() }) { Text("Try USB again") }
                }
            }
        }
    }
}
