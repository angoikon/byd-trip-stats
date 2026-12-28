package com.byd.tripstats.ui.screens.dashboard

import androidx.annotation.DrawableRes
import com.byd.tripstats.R
import com.byd.tripstats.data.config.CarCatalog
import com.byd.tripstats.data.config.CarConfig

/**
 * The car bodies the Essentials layout has a picture for. Trims and regional nameplates of one body
 * share it, so a picture is drawn once per body rather than once per catalog entry. [imageName] is
 * the picture's file name in `res/drawable-nodpi/` without the extension: a 1600 × 893 WebP, the
 * same dusk scene for every car. The full-size originals are kept out of git in `art/car-originals/`.
 */
enum class CarBody(val imageName: String) {
    SEAL("car_seal"),
    SEAL_U("car_seal_u"),
    SEAL_6("car_seal_6"),
    SEAL_7("car_seal_7"),
    SEALION_5("car_sealion_5"),
    SEALION_7("car_sealion_7"),
    DOLPHIN("car_dolphin"),
    SEAGULL("car_seagull"),
    ATTO_2("car_atto_2"),
    ATTO_3("car_atto_3"),
    ATTO_3_EVO("car_atto_3_evo"),
    M6("car_m6"),
    HAN("car_han"),
    TANG("car_tang"),
    SONG_PRO("car_song_pro"),
    SHARK_6("car_shark_6"),
}

object CarImages {

    /**
     * Every catalog car's body. Keyed by the catalog's own entries, not by id strings, so a renamed
     * id can't silently lose its picture; CarImagesTest checks that every car has one.
     */
    private val bodyByCarId: Map<String, CarBody> = buildMap {
        fun body(body: CarBody, vararg cars: CarConfig) = cars.forEach { put(it.id, body) }
        with(CarCatalog) {
            body(CarBody.SEAL, BYD_SEAL_DYNAMIC_RWD, BYD_SEAL_PREMIUM_RWD, BYD_SEAL_EXCELLENCE)
            // Seal U, sold as Song Plus in China and as Sealion 6 in other markets, EV and DM-i.
            body(
                CarBody.SEAL_U,
                BYD_SEAL_U_COMFORT, BYD_SEAL_U_DESIGN,
                BYD_SEAL_U_DM_I, BYD_SEAL_U_DM_I_COMFORT, BYD_SEAL_U_DM_I_DESIGN_AWD,
                BYD_SEAL_U_DM_I_BOOST_MY2027, BYD_SEAL_U_DM_I_COMFORT_MY2027, BYD_SEAL_U_DM_I_DESIGN_MY2027,
                BYD_SONG_PLUS_DM_I,
                BYD_SEALION_6_EV_STANDARD, BYD_SEALION_6_EV_EXTENDED,
                BYD_SEALION_6_DMI_PREMIUM, BYD_SEALION_6_DMI_PERFORMANCE,
            )
            body(CarBody.SEAL_6, BYD_SEAL_6_PREMIUM_95KW, BYD_SEAL_6_PREMIUM_160KW)
            body(CarBody.SEAL_7, BYD_SEAL_7_DM_I)
            body(CarBody.SEALION_5, BYD_SEALION_5_DMI_COMFORT, BYD_SEALION_5_DMI_DESIGN)
            body(CarBody.SEALION_7, BYD_SEALION_7, BYD_SEALION_7_STANDARD, BYD_SEALION_7_DESIGN, BYD_SEALION_7_PERFORMANCE)
            body(CarBody.DOLPHIN, BYD_DOLPHIN_STANDARD, BYD_DOLPHIN_EXTENDED)
            // Seagull, sold as Dolphin Surf, Dolphin Mini and Atto 1.
            body(
                CarBody.SEAGULL,
                BYD_SEAGULL_ACTIVE, BYD_SEAGULL_FLYING, BYD_SEAGULL_GSI_380,
                BYD_DOLPHIN_SURF_ACTIVE, BYD_DOLPHIN_SURF_BOOST, BYD_DOLPHIN_SURF_COMFORT,
            )
            body(CarBody.ATTO_2, BYD_ATTO_2_ACTIVE, BYD_ATTO_2_BOOST, BYD_ATTO_2_COMFORT)
            body(CarBody.ATTO_3, BYD_ATTO_3_SR, BYD_ATTO_3, BYD_ATTO_3_PREMIUM)
            body(CarBody.ATTO_3_EVO, BYD_ATTO_3_EVO_DESIGN, BYD_ATTO_3_EVO_EXCELLENCE)
            body(CarBody.M6, BYD_M6_STANDARD_120KW, BYD_M6_SUPERIOR_100KW, BYD_M6_SUPERIOR_150KW)
            body(CarBody.HAN, BYD_HAN_EV, BYD_HAN_EV_AWD, BYD_HAN_DM_I)
            body(CarBody.TANG, BYD_TANG_EV, BYD_TANG_DM_I)
            body(CarBody.SONG_PRO, BYD_SONG_PRO_DM_I_GL, BYD_SONG_PRO_DM_I_GS)
            body(CarBody.SHARK_6, BYD_SHARK_6_AWD)
        }
    }

    /** The body of the car with [carId]; null with no car chosen or an id the catalog doesn't have. */
    fun bodyFor(carId: String?): CarBody? = carId?.let { bodyByCarId[it] }

    /**
     * The picture for [body], named in full: R8's resource shrinking drops a picture nothing
     * references, so it can't be looked up from [CarBody.imageName] at run time. CarImagesTest
     * checks that each body gets the file its [CarBody.imageName] names.
     */
    @DrawableRes
    fun imageFor(body: CarBody): Int = when (body) {
        CarBody.SEAL -> R.drawable.car_seal
        CarBody.SEAL_U -> R.drawable.car_seal_u
        CarBody.SEAL_6 -> R.drawable.car_seal_6
        CarBody.SEAL_7 -> R.drawable.car_seal_7
        CarBody.SEALION_5 -> R.drawable.car_sealion_5
        CarBody.SEALION_7 -> R.drawable.car_sealion_7
        CarBody.DOLPHIN -> R.drawable.car_dolphin
        CarBody.SEAGULL -> R.drawable.car_seagull
        CarBody.ATTO_2 -> R.drawable.car_atto_2
        CarBody.ATTO_3 -> R.drawable.car_atto_3
        CarBody.ATTO_3_EVO -> R.drawable.car_atto_3_evo
        CarBody.M6 -> R.drawable.car_m6
        CarBody.HAN -> R.drawable.car_han
        CarBody.TANG -> R.drawable.car_tang
        CarBody.SONG_PRO -> R.drawable.car_song_pro
        CarBody.SHARK_6 -> R.drawable.car_shark_6
    }
}
