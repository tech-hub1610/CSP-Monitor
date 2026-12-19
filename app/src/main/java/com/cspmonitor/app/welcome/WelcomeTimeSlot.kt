package com.cspmonitor.app.welcome

import com.cspmonitor.app.R
import java.time.LocalTime

/**
 * Time-of-day category for the welcome banner. Each category owns its greeting,
 * its Pixabay search phrases, and the bundled image used when nothing is cached
 * or downloadable.
 */
enum class WelcomeTimeSlot(
    val greeting: String,
    val queries: List<String>,
    val fallbackResId: Int
) {
    MORNING(
        greeting = "Good morning",
        queries = listOf(
            "sunrise landscape",
            "morning nature",
            "morning flowers landscape",
            "bright morning landscape"
        ),
        fallbackResId = R.drawable.welcome_morning
    ),
    AFTERNOON(
        greeting = "Good afternoon",
        queries = listOf(
            "sunny landscape",
            "garden landscape",
            "blue sky landscape",
            "green meadow landscape"
        ),
        fallbackResId = R.drawable.welcome_afternoon
    ),
    EVENING(
        greeting = "Good evening",
        queries = listOf(
            "sunset landscape",
            "golden hour landscape",
            "dusk landscape"
        ),
        fallbackResId = R.drawable.welcome_evening
    ),
    NIGHT(
        greeting = "Good night",
        queries = listOf(
            "moonlight landscape",
            "starry night landscape",
            "peaceful night landscape"
        ),
        fallbackResId = R.drawable.welcome_evening
    );

    companion object {
        fun fromHour(hour: Int): WelcomeTimeSlot = when (hour) {
            in 5..11 -> MORNING
            in 12..16 -> AFTERNOON
            in 17..20 -> EVENING
            else -> NIGHT
        }

        fun now(clock: LocalTime = LocalTime.now()): WelcomeTimeSlot = fromHour(clock.hour)
    }
}
