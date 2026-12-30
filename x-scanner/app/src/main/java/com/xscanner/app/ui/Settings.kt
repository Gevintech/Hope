package com.xscanner.app.ui

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xscanner.app.*
import com.xscanner.app.pdf.PageSize

@Composable
fun SettingsScreen(vm: AppViewModel) = Column(Modifier.fillMaxSize()) {
    Bar("Settings", vm::back)
    val activity = LocalActivity.current
    val s = vm.settings
    val library by vm.state.collectAsStateWithLifecycle()
    val adChoices by vm.rewards.privacyOptionsRequired.collectAsStateWithLifecycle()
    val minutes = proMinutes(vm)
    val premium by vm.premium.active.collectAsStateWithLifecycle()
    val plans by vm.premium.plans.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Group("Appearance") {
                Pick(Icons.Rounded.Palette, "Theme", s.theme, Theme.entries) { s.theme = it }
            }
        }
        item {
            Group("Scanning") {
                Switched(Icons.Rounded.PhotoCamera, "Show scan options", "The camera button asks what you're scanning", s.scanMenu) { s.scanMenu = it }
                Switched(Icons.Rounded.TextFields, "Offer digital copy", "After a scan, asks if words should become sharp text", s.offerDigital) { s.offerDigital = it }
                Pick(Icons.Rounded.AutoFixHigh, "Color for new scans", s.scanColor, ScanColor.entries) { s.scanColor = it }
                Pick(Icons.Rounded.HighQuality, "Scan quality", s.quality, Quality.entries) { s.quality = it }
                Pick(Icons.Rounded.Description, "Page size", s.pageSize, PageSize.entries) { s.pageSize = it }
                Pick(Icons.Rounded.Edit, "Names for new scans", s.nameStyle, NameStyle.entries) { s.nameStyle = it }
            }
        }
        item {
            Group("Files") {
                Pick(Icons.AutoMirrored.Rounded.Sort, "Sort files by", s.sort, Sort.entries) { s.sort = it }
                Row(Icons.Rounded.Archive, "Back up all files", if (library.docs.isEmpty()) "Nothing to back up yet" else "Save every PDF in one ZIP file") { vm.backUp() }
                Row(Icons.Rounded.Storage, "Storage used", "${files(library.docs.size)}, ${size(library.docs.sumOf { it.size })}")
            }
        }
        item {
            Group("Security") {
                Switched(Icons.Rounded.Lock, "App lock", "Ask for your phone's PIN, pattern or fingerprint", s.appLock) { on ->
                    if (on && activity?.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true) vm.say("Set a screen lock in your phone's settings first")
                    else s.appLock = on
                }
                Switched(Icons.Rounded.VisibilityOff, "Block screenshots", "Also hides the app in your recent apps", s.hideScreen) { s.hideScreen = it }
            }
        }
        item {
            Group("Premium") {
                if (premium) Row(Icons.Rounded.WorkspacePremium, "Premium is active", "Change or cancel it in Google Play") { vm.browse(manageUrl()) }
                else {
                    Row(Icons.Rounded.WorkspacePremium, "Go Premium", plans.find { it.trialDays > 0 }?.let { "Free for ${it.trialDays} days" } ?: "Every tool, no ads") { vm.open(Screen.Premium) }
                    Row(Icons.Rounded.PlayCircle, "Open Pro tools with an ad", if (minutes > 0) "Open for $minutes more minutes" else "One ad opens them for ${com.xscanner.app.ads.REWARD_MINUTES} minutes") { activity?.let(vm::watchAd) }
                }
                Row(Icons.Rounded.Restore, "Restore purchase", "If you subscribed on another phone") { vm.premium.refresh(asked = true) }
            }
        }
        item {
            Group("Privacy") {
                Text(
                    "Your documents stay on this phone. Scanning, text recognition and PDF tools all run here, and nothing you scan is uploaded. " +
                        "Uninstalling the app deletes your documents, so back up anything important.\n\n" +
                        "Premium is paid through Google Play, which handles your payment details; we never see them. Without Premium, Pro tools are paid for by ads. Google's ad and scanning components use the internet and may collect device, ad and usage data. They never send your documents.",
                    Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Icons.Rounded.PrivacyTip, "Privacy policy") { vm.browse(BuildConfig.PRIVACY_URL) }
                if (adChoices) Row(Icons.Rounded.AdsClick, "Ad privacy choices") { activity?.let(vm.rewards::showPrivacyOptions) }
            }
        }
        item {
            Group("About") {
                Row(Icons.Rounded.Star, "Rate X Scanner", "Opens Google Play") { vm.browse(STORE_URL) }
                Row(Icons.Rounded.Share, "Tell a friend", "Share a link to the app") { vm.shareText("X Scanner turns your phone into a document scanner: $STORE_URL") }
                Row(Icons.Rounded.Info, "Version", BuildConfig.VERSION_NAME)
            }
        }
    }
}

private const val STORE_URL = "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

private fun files(n: Int) = if (n == 1) "1 file" else "$n files"

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) = Column {
    Text(title, Modifier.padding(start = 6.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 6.dp), content = content)
}

@Composable
private fun Line(icon: ImageVector, title: String, detail: String?, modifier: Modifier, end: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end()
}

@Composable
private fun Row(icon: ImageVector, title: String, detail: String? = null, onClick: (() -> Unit)? = null) =
    Line(icon, title, detail, if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier) {
        if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

@Composable
private fun Switched(icon: ImageVector, title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Line(icon, title, detail, Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange)) { Switch(on, null) }

@Composable
private fun <T : Option> Pick(icon: ImageVector, title: String, current: T, options: List<T>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(icon, title, current.label) { open = true }
    if (open) AlertDialog(
        { open = false },
        confirmButton = { TextButton({ open = false }) { Text("Cancel") } },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { o -> Choice(o.label, o.detail, o == current) { onPick(o); open = false } }
            }
        },
    )
}

/** Covers the app until the phone's own PIN, pattern or fingerprint is given. */
@Composable
fun LockScreen(vm: AppViewModel) {
    val activity = LocalActivity.current ?: return
    val confirm = rememberLauncherForActivityResult(StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) vm.unlockApp() }
    fun ask() {
        @Suppress("DEPRECATION") // The replacement needs another library and does the same on old phones.
        val intent = activity.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("X Scanner", "Unlock to see your documents")
        // Null means the phone no longer has a screen lock, so there is nothing left to ask for.
        if (intent == null) vm.unlockApp() else confirm.launch(intent)
    }
    LaunchedEffect(Unit) { ask() }
    Surface(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) {}, color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
            Text("X Scanner is locked", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Button(::ask, Modifier.padding(top = 20.dp)) { Text("Unlock") }
        }
    }
}
