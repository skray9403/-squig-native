package dev.squignative.app

/**
 * Built-in, parameter-based target starting points. These are generated profiles,
 * not measured headphone responses or reproductions of third-party target curves.
 */
data class TargetPreset(
    val id: String,
    val name: String,
    val description: String,
    val config: TargetConfig
)

object TargetPresetCatalog {
    val presets = listOf(
        TargetPreset(
            id = "balanced",
            name = "Balanced",
            description = "Moderate bass lift with a smooth upper-mid emphasis.",
            config = TargetConfig(3.0f, 6.0f, 3000f, -0.6f, 0f)
        ),
        TargetPreset(
            id = "even",
            name = "Even",
            description = "A restrained low shelf and moderate ear-gain region.",
            config = TargetConfig(1.5f, 5.5f, 3000f, -0.4f, 0f)
        ),
        TargetPreset(
            id = "light-bass",
            name = "Light bass",
            description = "Minimal bass lift with a softer upper-mid emphasis.",
            config = TargetConfig(0f, 5f, 2800f, -0.2f, 0f)
        ),
        TargetPreset(
            id = "bass-lift",
            name = "Bass lift",
            description = "Stronger low-frequency shelf while retaining ear gain.",
            config = TargetConfig(6f, 6f, 3000f, -0.8f, 0f)
        ),
        TargetPreset(
            id = "warm",
            name = "Warm",
            description = "Elevated bass with a gentler upper-frequency tilt.",
            config = TargetConfig(4.5f, 5f, 2800f, -1.2f, -1f)
        ),
        TargetPreset(
            id = "bright",
            name = "Bright",
            description = "Lean bass with more upper-mid and air energy.",
            config = TargetConfig(1.5f, 6.5f, 3400f, 0.2f, 2f)
        )
    )
}
