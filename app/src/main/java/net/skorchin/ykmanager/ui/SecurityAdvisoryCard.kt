package net.skorchin.ykmanager.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.skorchin.ykmanager.yubi.AppViewModel
import net.skorchin.ykmanager.yubi.KeyInfo
import net.skorchin.ykmanager.yubi.SecurityAdvisories
import net.skorchin.ykmanager.yubi.SecurityAdvisories.Advisory
import net.skorchin.ykmanager.yubi.SecurityAdvisories.Severity

/** Stable id for remembering reviewed advisories per key: the serial, or the model and firmware. */
private fun advisoryKeyId(k: KeyInfo): String =
    (k.deviceInfo?.serialNumber ?: k.serial)?.let { "sn$it" } ?: "fw${k.version}-${k.name}"

/**
 * Home screen "Key security" card: the Yubico security advisories that apply to the connected
 * key's firmware. Calm by design: one line per advisory, severity as Yubico rates it, and the
 * full explanation one tap away. Reviewed advisories fold into a "Show reviewed" line.
 */
@Composable
fun SecurityAdvisoryCard(vm: AppViewModel, k: KeyInfo) {
    val facts = SecurityAdvisories.factsFor(k)
    val matches = remember(facts) { facts?.let { SecurityAdvisories.forFacts(it) } ?: emptyList() }
    val reviewed by vm.settings.reviewedAdvisories.collectAsStateWithLifecycle()
    val keyId = advisoryKeyId(k)
    var open by remember { mutableStateOf<Advisory?>(null) }
    var showReviewed by remember(keyId) { mutableStateOf(false) }
    val context = LocalContext.current

    val isReviewed = { a: Advisory -> "$keyId|${a.id}" in reviewed }
    val active = matches.filterNot(isReviewed)
    val done = matches.filter(isReviewed)

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (active.isEmpty()) Icons.Filled.VerifiedUser else Icons.Filled.Info,
                contentDescription = null,
                tint = if (active.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            SectionTitle("Key security")
        }
        Spacer(Modifier.height(6.dp))
        when {
            facts == null -> Hint("FobHelm couldn't read this key's firmware version, so it can't check Yubico's security advisories.")
            matches.isEmpty() -> Text(
                "No known Yubico security advisories for firmware ${facts.versionText}.",
                style = MaterialTheme.typography.bodyMedium,
            )
            active.isEmpty() -> Text(
                "You've reviewed the ${if (done.size == 1) "advisory" else "${done.size} advisories"} for firmware ${facts.versionText}.",
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> Text(
                "${active.size} known ${if (active.size == 1) "issue" else "issues"} for firmware ${facts.versionText}. " +
                    "Firmware can't be updated, so these stay with the key. Tap one for details.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        active.forEach { a ->
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            AdvisoryRow(a) { open = a }
        }
        if (done.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { showReviewed = !showReviewed }) {
                Text(if (showReviewed) "Hide reviewed" else "Show reviewed (${done.size})")
            }
            if (showReviewed) done.forEach { a ->
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                AdvisoryRow(a, dimmed = true) { open = a }
            }
        }
        if (facts != null) {
            Spacer(Modifier.height(6.dp))
            Hint("Checked against Yubico's advisories through ${SecurityAdvisories.CHECKED_THROUGH}, without going online.")
        }
    }

    open?.let { a ->
        val wasReviewed = isReviewed(a)
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text("${a.id}: ${a.title}") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SeverityChip(a.severity)
                    DetailBlock("Affected firmware", a.affected)
                    DetailBlock("What an attacker needs", a.attackNeeds)
                    DetailBlock("When it matters", a.appliesWhen)
                    DetailBlock("What you can do", a.whatToDo)
                    a.cve?.let { Hint(it) }
                    TextButton(
                        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, a.url.toUri())) } },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) { Text("Read Yubico's advisory") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.settings.setAdvisoryReviewed(keyId, a.id, !wasReviewed)
                    open = null
                }) { Text(if (wasReviewed) "Show again" else "Mark as reviewed") }
            },
            dismissButton = { TextButton(onClick = { open = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun AdvisoryRow(a: Advisory, dimmed: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeverityChip(a.severity)
                Spacer(Modifier.width(8.dp))
                Text(a.id, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                a.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text(a.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = "Details", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SeverityChip(s: Severity) {
    val (bg, fg) = when (s) {
        Severity.MODERATE -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        Severity.LOW -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        Severity.NOT_RATED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(50)) {
        Text(
            if (s == Severity.NOT_RATED) s.label else "${s.label} severity",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun DetailBlock(label: String, body: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}
