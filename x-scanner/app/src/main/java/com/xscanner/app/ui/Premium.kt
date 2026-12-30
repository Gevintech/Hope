package com.xscanner.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xscanner.app.AppViewModel
import com.xscanner.app.BuildConfig
import com.xscanner.app.Screen
import com.xscanner.app.Sheet
import com.xscanner.app.Tool
import com.xscanner.app.ads.Plan
import com.xscanner.app.ads.Premium
import com.xscanner.app.ads.REWARD_MINUTES
import com.xscanner.app.ads.saving

/** Whether Pro tools are open, by subscription or by a recent ad. */
@Composable
fun proOpen(vm: AppViewModel): Boolean {
    val premium by vm.premium.active.collectAsStateWithLifecycle()
    return premium || proMinutes(vm) > 0
}

/** What paying costs, in the words Google asks for: when it starts, how much, how often, how to stop. */
fun Plan.terms(): String {
    val each = "$price every ${if (yearly) "year" else "month"}"
    return if (trialDays > 0) "$nothing for $trialDays days, then $each until you cancel. Cancel in Google Play before the trial ends and you pay nothing."
    else "$each until you cancel. Cancel any time in Google Play."
}

fun manageUrl() = "https://play.google.com/store/account/subscriptions?sku=${Premium.PRODUCT}&package=${BuildConfig.APPLICATION_ID}"

@Composable
fun PremiumScreen(vm: AppViewModel) = Column(Modifier.fillMaxSize()) {
    val activity = LocalActivity.current
    val plans by vm.premium.plans.collectAsStateWithLifecycle()
    val active by vm.premium.active.collectAsStateWithLifecycle()
    Bar("Premium", vm::back)
    if (active) return@Column Empty(Icons.Rounded.WorkspacePremium, "Premium is active", "Every tool is open and there are no ads. Thank you for supporting X Scanner.") {
        OutlinedButton({ vm.browse(manageUrl()) }) { Text("Manage subscription") }
    }
    var yearly by remember { mutableStateOf(true) }
    val plan = plans.find { it.yearly == yearly } ?: plans.firstOrNull()
    // Only promises a free start while the chosen plan has one.
    val trial = plan?.trialDays ?: 0
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(Color(0xFF1C74E8), Color(0xFF0549B0)))).padding(22.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Icon(Icons.Rounded.WorkspacePremium, null, Modifier.size(34.dp))
                Text(if (trial > 0) "Try Premium free for\u00A0$trial\u00A0days" else "Go Premium", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.headlineSmall)
                if (trial > 0) Text("Pay ${plan?.nothing} today", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
        Column(Modifier.padding(vertical = 14.dp, horizontal = 4.dp), Arrangement.spacedBy(10.dp)) {
            listOf(
                "All ${Tool.entries.count { it.pro }} Pro tools, always open", "Whole books in one scan", "Text from scans, and Word files", "No ads",
            ).forEach { line ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(22.dp), tint = Color(0xFF17A857))
                    Text(line, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        val saved = saving(plans.find { !it.yearly }, plans.find { it.yearly })
        plans.forEach { p ->
            PlanCard(p, p == plan, if (p.yearly && saved > 0) "Save $saved%" else null) { yearly = p.yearly }
        }
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (plan != null) {
            Text(plan.terms(), Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Button({ activity?.let { vm.premium.buy(it, plan) } }, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(16.dp)) {
                Text(if (plan.trialDays > 0) "Start ${plan.trialDays}-day free trial" else "Subscribe for ${plan.price}")
            }
        } else {
            Text("Plans can't be loaded from Google Play right now.", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button({ vm.premium.refresh(asked = true) }, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(16.dp)) { Text("Try again") }
        }
        Row {
            TextButton({ vm.premium.refresh(asked = true) }) { Text("Restore") }
            TextButton({ vm.browse(BuildConfig.PRIVACY_URL) }) { Text("Privacy") }
            TextButton(vm::back) { Text("Not now") }
        }
    }
}

@Composable
private fun PlanCard(plan: Plan, on: Boolean, badge: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(18.dp))
        .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
        .border(2.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
        .selectable(on, role = Role.RadioButton, onClick = onClick).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(on, null)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (plan.yearly) "Yearly" else "Monthly", style = MaterialTheme.typography.titleMedium)
            if (badge != null) Text(badge, Modifier.padding(start = 8.dp).background(Color(0xFF0E7A3E), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        if (plan.trialDays > 0) Text("${plan.trialDays} days free first", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(plan.price, style = MaterialTheme.typography.titleMedium)
        Text(if (plan.yearly) "a year" else "a month", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Home screen invitation. Falls back to the ad when Google Play has nothing to sell. */
@Composable
fun PremiumBanner(vm: AppViewModel) {
    val plans by vm.premium.plans.collectAsStateWithLifecycle()
    val trial = plans.find { it.trialDays > 0 }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color(0xFF1C74E8), Color(0xFF0549B0))))
            .clickable { if (plans.isEmpty()) vm.sheet = Sheet.Pro(null) else vm.open(Screen.Premium) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (plans.isEmpty()) Icons.Rounded.PlayCircle else Icons.Rounded.WorkspacePremium, null, Modifier.size(28.dp), tint = Color.White)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                when { trial != null -> "Try Premium free for ${trial.trialDays} days"; plans.isNotEmpty() -> "Go Premium"; else -> "Open every Pro tool" },
                color = Color.White, style = MaterialTheme.typography.titleSmall,
            )
            Text(
                when {
                    trial != null -> "${trial.nothing} today, then ${trial.price} a ${if (trial.yearly) "year" else "month"}. Cancel any time."
                    plans.isNotEmpty() -> "Every tool, no ads"
                    else -> "Watch one ad for $REWARD_MINUTES minutes"
                },
                color = Color.White, style = MaterialTheme.typography.bodySmall,
            )
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Color.White)
    }
}
