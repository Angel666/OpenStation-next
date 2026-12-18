package com.openstation.launcher.audio

import android.annotation.TargetApi
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import org.json.JSONObject
import java.util.WeakHashMap
import kotlin.math.abs

internal data class PostEqBandSpec(val cutoffHz: Float, val gainDb: Float)

internal data class PostEqInputSpec(val cutoffHz: Double, val gainDb: Double)

internal data class MbcInputSpec(
    val enabled: Boolean,
    val cutoffHz: Double,
    val attackMs: Double,
    val releaseMs: Double,
    val ratio: Double,
    val thresholdDb: Double,
    val kneeWidthDb: Double,
    val preGainDb: Double,
    val postGainDb: Double
)

internal data class LimiterInputSpec(
    val enabled: Boolean,
    val attackMs: Double,
    val releaseMs: Double,
    val ratio: Double,
    val thresholdDb: Double,
    val postGainDb: Double
)

internal data class MbcBandSpec(
    val enabled: Boolean,
    val cutoffHz: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val ratio: Float,
    val thresholdDb: Float,
    val kneeWidthDb: Float,
    val preGainDb: Float,
    val postGainDb: Float
)

internal data class LimiterSpec(
    val enabled: Boolean,
    val attackMs: Float,
    val releaseMs: Float,
    val ratio: Float,
    val thresholdDb: Float,
    val postGainDb: Float
)

internal data class DspCommand(
    val enabled: Boolean,
    val preset: String,
    val preGainDb: Float,
    val postEqBands: List<PostEqBandSpec>,
    val mbcEnabled: Boolean,
    val mbcBands: List<MbcBandSpec>,
    val limiter: LimiterSpec
)

internal object DspEffectMapper {
    val DEFAULT_PRE_EQ_FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val DEFAULT_POST_EQ_FREQS = floatArrayOf(40f, 110f, 320f, 1800f, 6500f, 13500f)
    val DEFAULT_MBC_CUTOFFS = floatArrayOf(240f, 3200f, 22000f)

    fun finiteOr(v: Double, fallback: Float): Float =
        if (v.isFinite()) v.toFloat() else fallback

    fun resolvePreEqWithBassBoost(bands10: FloatArray, bassBoostPct: Int): FloatArray {
        val out = FloatArray(10) { i ->
            val v = if (i < bands10.size && bands10[i].isFinite()) bands10[i] else 0f
            v.coerceIn(-12f, 12f)
        }
        val pct = bassBoostPct.coerceIn(0, 100) / 100f
        if (pct > 0f) {
            out[0] = (out[0] + pct * 3.5f).coerceIn(-12f, 12f) // 31 Hz
            out[1] = (out[1] + pct * 2.5f).coerceIn(-12f, 12f) // 62 Hz
            out[2] = (out[2] + pct * 1.2f).coerceIn(-12f, 12f) // 125 Hz
        }
        return out
    }

    /**
     * Prevents digital full-scale clipping and limiter pumping when PreEQ (10-band + bass boost),
     * MBC postGain, and PostEQ stack positive boosts on a 0 dBFS stream.
     */
    fun compensateHeadroom(
        cmd: DspCommand,
        preEqBands10: FloatArray?,
        preEqFreqs: FloatArray = DEFAULT_PRE_EQ_FREQS
    ): DspCommand {
        val hasPreEq = preEqBands10 != null && preEqBands10.size >= preEqFreqs.size && preEqFreqs.isNotEmpty()
        val preGains = if (hasPreEq) {
            FloatArray(preEqFreqs.size) { i ->
                val v = preEqBands10!![i]
                if (v.isFinite()) v.coerceIn(-12f, 12f) else 0f
            }
        } else {
            FloatArray(0)
        }

        val postActive = cmd.enabled && cmd.postEqBands.any { abs(it.gainDb) > 0.02f }
        val postFreqs = if (postActive) FloatArray(cmd.postEqBands.size) { cmd.postEqBands[it].cutoffHz } else FloatArray(0)
        val postGains = if (postActive) FloatArray(cmd.postEqBands.size) { cmd.postEqBands[it].gainDb } else FloatArray(0)

        fun mbcGainAt(hz: Float): Float {
            if (!cmd.mbcEnabled || cmd.mbcBands.isEmpty()) return 0f
            val band = cmd.mbcBands.firstOrNull { hz <= it.cutoffHz } ?: cmd.mbcBands.last()
            return if (band.enabled) (band.preGainDb + band.postGainDb) else 0f
        }

        var peakBoostDb = 0f
        for (hz in preEqFreqs) {
            val pre = if (hasPreEq) EqBandSelection.gainAtFrequency(preEqFreqs, preGains, hz) else 0f
            val post = if (postActive && postFreqs.isNotEmpty()) EqBandSelection.gainAtFrequency(postFreqs, postGains, hz) else 0f
            peakBoostDb = maxOf(peakBoostDb, pre + post + mbcGainAt(hz))
        }
        for (hz in postFreqs) {
            val pre = if (hasPreEq) EqBandSelection.gainAtFrequency(preEqFreqs, preGains, hz) else 0f
            val post = EqBandSelection.gainAtFrequency(postFreqs, postGains, hz)
            peakBoostDb = maxOf(peakBoostDb, pre + post + mbcGainAt(hz))
        }

        val limPost = if (cmd.limiter.enabled) cmd.limiter.postGainDb else 0f
        val effectiveLim = if (cmd.limiter.enabled) {
            cmd.limiter.copy(attackMs = minOf(cmd.limiter.attackMs, 0.5f))
        } else {
            cmd.limiter
        }

        if (peakBoostDb <= 0.25f && limPost <= 0.05f) {
            return if (effectiveLim != cmd.limiter) cmd.copy(limiter = effectiveLim) else cmd
        }

        val maxAllowedPreGain = (-(peakBoostDb + limPost + 0.75f)).coerceIn(-18f, 12f)
        val compensatedPreGain = minOf(cmd.preGainDb, maxAllowedPreGain).coerceIn(-18f, 12f)
        return cmd.copy(preGainDb = compensatedPreGain, limiter = effectiveLim)
    }

    fun resolveDspCommand(
        enabled: Boolean,
        preset: String,
        preGainDb: Double,
        postEqInputs: List<PostEqInputSpec>,
        mbcEnabledFlag: Boolean,
        mbcInputs: List<MbcInputSpec>,
        limiterInput: LimiterInputSpec?
    ): DspCommand {
        val cleanPreset = preset.ifBlank { "studio" }
        val cleanPreGain = if (enabled) finiteOr(preGainDb, 0f).coerceIn(-18f, 12f) else 0f

        val postBands = ArrayList<PostEqBandSpec>(DEFAULT_POST_EQ_FREQS.size)
        for (i in DEFAULT_POST_EQ_FREQS.indices) {
            val item = postEqInputs.getOrNull(i)
            val hz = finiteOr(item?.cutoffHz ?: DEFAULT_POST_EQ_FREQS[i].toDouble(), DEFAULT_POST_EQ_FREQS[i])
                .coerceIn(20f, 22000f)
            val gdb = if (enabled && item != null) {
                finiteOr(item.gainDb, 0f).coerceIn(-12f, 12f)
            } else {
                0f
            }
            postBands.add(PostEqBandSpec(hz, gdb))
        }

        val mbcEnabled = enabled && mbcEnabledFlag
        val mbcBands = ArrayList<MbcBandSpec>(DEFAULT_MBC_CUTOFFS.size)
        var prevCutoff = 20f
        for (i in DEFAULT_MBC_CUTOFFS.indices) {
            val item = mbcInputs.getOrNull(i)
            val rawCutoff = finiteOr(item?.cutoffHz ?: DEFAULT_MBC_CUTOFFS[i].toDouble(), DEFAULT_MBC_CUTOFFS[i])
            val cutoff = maxOf(prevCutoff + 10f, rawCutoff).coerceAtMost(24000f)
            prevCutoff = cutoff
            val ratio = finiteOr(item?.ratio ?: 1.0, 1f).coerceIn(1f, 20f)
            val thresh = finiteOr(item?.thresholdDb ?: -18.0, -18f).coerceIn(-60f, 0f)
            val atk = finiteOr(item?.attackMs ?: 5.0, 5f).coerceIn(0.5f, 100f)
            val rel = finiteOr(item?.releaseMs ?: 110.0, 110f).coerceIn(10f, 1000f)
            val knee = finiteOr(item?.kneeWidthDb ?: 6.0, 6f).coerceIn(0f, 24f)
            val preG = finiteOr(item?.preGainDb ?: 0.0, 0f).coerceIn(-12f, 12f)
            val postG = finiteOr(item?.postGainDb ?: 0.0, 0f).coerceIn(-12f, 12f)
            val bEn = mbcEnabled && (item?.enabled ?: true)
            mbcBands.add(MbcBandSpec(bEn, cutoff, atk, rel, ratio, thresh, knee, preG, postG))
        }

        val lim = LimiterSpec(
            enabled = limiterInput?.enabled ?: true,
            attackMs = finiteOr(limiterInput?.attackMs ?: 1.5, 1.5f).coerceIn(0.1f, 50f),
            releaseMs = finiteOr(limiterInput?.releaseMs ?: 80.0, 80f).coerceIn(10f, 500f),
            ratio = finiteOr(limiterInput?.ratio ?: if (enabled) 10.0 else 4.0, 4f).coerceIn(1f, 20f),
            thresholdDb = finiteOr(limiterInput?.thresholdDb ?: -0.5, -0.5f).coerceIn(-12f, 0f),
            postGainDb = finiteOr(limiterInput?.postGainDb ?: 0.0, 0f).coerceIn(-12f, 12f)
        )

        return DspCommand(
            enabled = enabled,
            preset = cleanPreset,
            preGainDb = cleanPreGain,
            postEqBands = postBands,
            mbcEnabled = mbcEnabled,
            mbcBands = mbcBands,
            limiter = lim
        )
    }

    fun parseDspCommand(obj: JSONObject): DspCommand {
        val enabled = obj.optBoolean("enabled", false)
        val preset = obj.optString("preset", "studio")
        val preGainDb = obj.optDouble("preGainDb", 0.0)

        val peqArr = obj.optJSONArray("postEqBands")
        val postEqInputs = ArrayList<PostEqInputSpec>(DEFAULT_POST_EQ_FREQS.size)
        for (i in DEFAULT_POST_EQ_FREQS.indices) {
            val bo = peqArr?.optJSONObject(i)
            postEqInputs.add(
                PostEqInputSpec(
                    cutoffHz = bo?.optDouble("cutoffHz", DEFAULT_POST_EQ_FREQS[i].toDouble())
                        ?: DEFAULT_POST_EQ_FREQS[i].toDouble(),
                    gainDb = bo?.optDouble("gainDb", 0.0) ?: 0.0
                )
            )
        }

        val mbcEnabledFlag = obj.optBoolean("mbcEnabled", false)
        val mbcArr = obj.optJSONArray("mbcBands")
        val mbcInputs = ArrayList<MbcInputSpec>(DEFAULT_MBC_CUTOFFS.size)
        for (i in DEFAULT_MBC_CUTOFFS.indices) {
            val bo = mbcArr?.optJSONObject(i)
            mbcInputs.add(
                MbcInputSpec(
                    enabled = bo?.optBoolean("enabled", true) ?: true,
                    cutoffHz = bo?.optDouble("cutoffHz", DEFAULT_MBC_CUTOFFS[i].toDouble())
                        ?: DEFAULT_MBC_CUTOFFS[i].toDouble(),
                    attackMs = bo?.optDouble("attackMs", 5.0) ?: 5.0,
                    releaseMs = bo?.optDouble("releaseMs", 110.0) ?: 110.0,
                    ratio = bo?.optDouble("ratio", 1.0) ?: 1.0,
                    thresholdDb = bo?.optDouble("thresholdDb", -18.0) ?: -18.0,
                    kneeWidthDb = bo?.optDouble("kneeWidthDb", 6.0) ?: 6.0,
                    preGainDb = bo?.optDouble("preGainDb", 0.0) ?: 0.0,
                    postGainDb = bo?.optDouble("postGainDb", 0.0) ?: 0.0
                )
            )
        }

        val limObj = obj.optJSONObject("limiter")
        val limInput = LimiterInputSpec(
            enabled = limObj?.optBoolean("enabled", true) ?: true,
            attackMs = limObj?.optDouble("attackMs", 1.5) ?: 1.5,
            releaseMs = limObj?.optDouble("releaseMs", 80.0) ?: 80.0,
            ratio = limObj?.optDouble("ratio", if (enabled) 10.0 else 4.0) ?: if (enabled) 10.0 else 4.0,
            thresholdDb = limObj?.optDouble("thresholdDb", -0.5) ?: -0.5,
            postGainDb = limObj?.optDouble("postGainDb", 0.0) ?: 0.0
        )

        return resolveDspCommand(
            enabled = enabled,
            preset = preset,
            preGainDb = preGainDb,
            postEqInputs = postEqInputs,
            mbcEnabledFlag = mbcEnabledFlag,
            mbcInputs = mbcInputs,
            limiterInput = limInput
        )
    }

    private val lastAppliedByEffect = WeakHashMap<Any, Pair<DspCommand, Boolean>>()

    @TargetApi(Build.VERSION_CODES.P)
    fun applyToDynamicsProcessing(dp: DynamicsProcessing, cmd: DspCommand, fullStages: Boolean) {
        val prevEntry = synchronized(lastAppliedByEffect) { lastAppliedByEffect[dp] }
        val prevRaw = prevEntry?.first
        val prevCmd = if (
            prevRaw != null &&
            prevEntry.second == fullStages &&
            prevRaw.postEqBands.size == cmd.postEqBands.size &&
            prevRaw.mbcBands.size == cmd.mbcBands.size
        ) prevRaw else null

        if (prevCmd == null || abs(prevCmd.preGainDb - cmd.preGainDb) > 1e-4f) {
            dp.setInputGainAllChannelsTo(cmd.preGainDb)
        }

        if (fullStages) {
            val postActive = cmd.enabled && cmd.postEqBands.any { abs(it.gainDb) > 0.02f }
            val prevPostActive = prevCmd != null && prevCmd.enabled && prevCmd.postEqBands.any { abs(it.gainDb) > 0.02f }
            if (prevCmd == null || prevPostActive != postActive) {
                val peq = DynamicsProcessing.Eq(true, postActive, cmd.postEqBands.size)
                cmd.postEqBands.forEachIndexed { idx, spec ->
                    peq.setBand(idx, DynamicsProcessing.EqBand(postActive, spec.cutoffHz, spec.gainDb))
                }
                dp.setPostEqAllChannelsTo(peq)
            } else {
                cmd.postEqBands.forEachIndexed { idx, spec ->
                    if (prevCmd.postEqBands[idx] != spec) {
                        dp.setPostEqBandAllChannelsTo(idx, DynamicsProcessing.EqBand(postActive, spec.cutoffHz, spec.gainDb))
                    }
                }
            }

            if (prevCmd == null || prevCmd.mbcEnabled != cmd.mbcEnabled) {
                val mbc = DynamicsProcessing.Mbc(true, cmd.mbcEnabled, cmd.mbcBands.size)
                cmd.mbcBands.forEachIndexed { idx, spec ->
                    mbc.setBand(
                        idx,
                        DynamicsProcessing.MbcBand(
                            spec.enabled,
                            spec.cutoffHz,
                            spec.attackMs,
                            spec.releaseMs,
                            spec.ratio,
                            spec.thresholdDb,
                            spec.kneeWidthDb,
                            -90f,
                            1f,
                            spec.preGainDb,
                            spec.postGainDb
                        )
                    )
                }
                dp.setMbcAllChannelsTo(mbc)
            } else {
                cmd.mbcBands.forEachIndexed { idx, spec ->
                    if (prevCmd.mbcBands[idx] != spec) {
                        dp.setMbcBandAllChannelsTo(
                            idx,
                            DynamicsProcessing.MbcBand(
                                spec.enabled,
                                spec.cutoffHz,
                                spec.attackMs,
                                spec.releaseMs,
                                spec.ratio,
                                spec.thresholdDb,
                                spec.kneeWidthDb,
                                -90f,
                                1f,
                                spec.preGainDb,
                                spec.postGainDb
                            )
                        )
                    }
                }
            }
        }

        if (prevCmd == null || prevCmd.limiter != cmd.limiter) {
            dp.setLimiterAllChannelsTo(
                DynamicsProcessing.Limiter(
                    true,
                    cmd.limiter.enabled,
                    0,
                    cmd.limiter.attackMs,
                    cmd.limiter.releaseMs,
                    cmd.limiter.ratio,
                    cmd.limiter.thresholdDb,
                    cmd.limiter.postGainDb
                )
            )
        }

        synchronized(lastAppliedByEffect) {
            lastAppliedByEffect[dp] = cmd to fullStages
        }
    }
}
