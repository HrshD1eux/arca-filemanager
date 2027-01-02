package com.Hrshd1eux.filemanager.testing

/**
 * Exhaustive Robolectric device/orientation/font-scale/locale/theme qualifier matrix.
 * Mirrors real phones, small budget phones, foldables, tablets, landscape phones,
 * accessibility font scales, and tall/long localized scripts.
 */
object DeviceMatrix {
    const val SMALL_320x568 = "w320dp-h568dp-port-xhdpi"
    const val SMALL_360x640 = "w360dp-h640dp-port-xxhdpi"
    const val MEDIUM_412x915 = "w412dp-h915dp-port-xxhdpi"
    const val LARGE_448x998 = "w448dp-h998dp-port-xxxhdpi"
    const val LANDSCAPE_PHONE = "w844dp-h390dp-land-xxhdpi"
    const val FOLDABLE_COVER = "w370dp-h840dp-port-xxhdpi"
    const val FOLDABLE_INNER_PORT = "w720dp-h840dp-port-xxhdpi"
    const val FOLDABLE_INNER_LAND = "w840dp-h720dp-land-xxhdpi"
    const val TABLET_PORT = "w800dp-h1280dp-port-xhdpi"
    const val TABLET_LAND = "w1280dp-h800dp-land-xhdpi"
    const val SMALL_DARK = "w360dp-h640dp-port-night-xxhdpi"
    const val SMALL_GERMAN = "de-rDE-w360dp-h640dp-port-xxhdpi"
    const val SMALL_RUSSIAN = "ru-rRU-w360dp-h640dp-port-xxhdpi"
    const val SMALL_HINDI = "hi-rIN-w360dp-h640dp-port-xxhdpi"
    const val SMALL_TAMIL = "ta-rIN-w360dp-h640dp-port-xxhdpi"
    const val SMALL_BENGALI = "bn-rBD-w360dp-h640dp-port-xxhdpi"

    data class Profile(
        val name: String,
        val qualifiers: String,
        val fontScale: Float = 1.0f,
        val isRtl: Boolean = false
    )

    val FULL_MATRIX: List<Profile> = listOf(
        Profile("small_320x568", SMALL_320x568),
        Profile("small_360x640", SMALL_360x640),
        Profile("medium_412x915", MEDIUM_412x915),
        Profile("large_448x998", LARGE_448x998),
        Profile("landscape_844x390", LANDSCAPE_PHONE),
        Profile("foldable_cover", FOLDABLE_COVER),
        Profile("foldable_inner_port", FOLDABLE_INNER_PORT),
        Profile("foldable_inner_land", FOLDABLE_INNER_LAND),
        Profile("tablet_port", TABLET_PORT),
        Profile("tablet_land", TABLET_LAND),
        Profile("fontscale_1_3", SMALL_360x640, fontScale = 1.3f),
        Profile("fontscale_2_0", SMALL_360x640, fontScale = 2.0f),
        Profile("small_dark", SMALL_DARK),
        Profile("small_rtl", SMALL_360x640, isRtl = true),
        Profile("locale_de", SMALL_GERMAN),
        Profile("locale_ru", SMALL_RUSSIAN),
        Profile("locale_hi", SMALL_HINDI),
        Profile("locale_ta", SMALL_TAMIL)
    )
}
