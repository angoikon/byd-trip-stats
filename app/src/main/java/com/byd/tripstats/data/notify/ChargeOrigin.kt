package com.byd.tripstats.data.notify

/**
 * How a charging session came to be recorded, which is the difference between a measurement and
 * an inference and belongs beside the numbers rather than being left for a consumer to guess.
 *
 * Not every charge is watched. A charge taken while the car is off can be reconstructed rather
 * than recorded, depending on whether the head unit stays awake through it: some keep the app
 * running for the whole session, others force-stop it at ignition-off and only find the charge at
 * the next start. Which of the three a car gives most is a property of that car, not of the app.
 *
 * [LIVE] was watched from plug to unplug. [RECOVERED] was watched and then abandoned when the app
 * was killed with the session open, so its samples are real but may stop before the charge did;
 * it is finalised on the next start. [SOC_ESTIMATE] was never watched at all: the session is
 * inferred from the state of charge the app saw at shutdown against the one it finds at wake-up.
 */
enum class ChargeOrigin(val wireName: String) {
    LIVE("live"),
    RECOVERED("recovered"),
    SOC_ESTIMATE("soc_estimate"),
    ;

    /**
     * Whether this close is news. Only a charge that ended just now is: a phone buzzing "charging
     * complete" about last night is a statement in the present tense that is no longer true.
     *
     * A live close always is. A reconstructed one never is: it is found at the next ignition,
     * hours after the charge. A recovered one usually isn't, for the same reason, but it is when
     * the session's last sample is at most [RECOVERED_NEWS_MS] old ([sinceLastSampleMs]) and the
     * charge didn't carry on after it ([chargeCarriedOn]). BYD's daily DiLink-3 restart does exactly that: it waits for a charge to
     * end and then goes within seconds, inside the pause hold that would have closed the session
     * live (dev Seal, 2026-11-28: #346 stopped at 04:41:47, the head unit restarted at 04:42:12,
     * the app closed the row at 04:43:38, and no "charging complete" came).
     *
     * The machine-readable channel ignores this and takes all three, which is the one place the
     * channels disagree.
     */
    fun isNews(sinceLastSampleMs: Long?, chargeCarriedOn: Boolean): Boolean = when (this) {
        LIVE -> true
        RECOVERED -> !chargeCarriedOn && sinceLastSampleMs != null && sinceLastSampleMs in 0..RECOVERED_NEWS_MS
        SOC_ESTIMATE -> false
    }

    companion object {
        /**
         * How recent a recovered session's last sample must be for its close to be news, checked
         * at the close and again at the push, a pause hold later. The same 15 minutes
         * `ChargingRepository` resumes a session within when the charge is still on. The daily
         * restart brings the app back about 1.5 min after the charge stops, a switch-off sweep
         * about 10 s, the background helper about 1.5 min.
         */
        const val RECOVERED_NEWS_MS = 15 * 60_000L
    }
}
