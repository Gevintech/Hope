package com.xscanner.app.ads

/** Debug builds can't reach the real products, so they show these. Tapping them buys nothing. */
fun samplePlans() = listOf(
    Plan(yearly = true, price = "$9.88", micros = 9_880_000, currency = "USD", trialDays = 5),
    Plan(yearly = false, price = "$1.80", micros = 1_800_000, currency = "USD", trialDays = 0),
)
