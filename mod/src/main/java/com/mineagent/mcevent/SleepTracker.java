// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (C) 2026 MineAgent

package com.mineagent.mcevent;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * “可以睡觉了”事件：从不能睡变为能睡时上报一次，并带上触发原因。
 *
 * <p>26.3 用原版环境属性 {@code BED_RULE} 判断能否睡觉；1.21.1 没有这个属性，这里按原版
 * {@code ServerPlayer#startSleepInBed} 的判定复刻：维度必须 {@code natural()}（下界 / 末地
 * 等不自然维度返回 false），且 {@code Level#isDay()} 为 false。
 * 1.21.1 的 {@code isDay()} 已经计入天空变暗（{@code skyDarken < 4}），所以夜晚和雷暴
 * 让天空变暗时都能睡，与游戏内“You can only sleep at night or during a thunderstorm”一致。
 *
 * <p>触发原因：
 * <ul>
 *   <li>{@code thunder}：状态变化时雷等级 &gt; 0；</li>
 *   <li>{@code night}：其余情况（入夜 / 天黑让睡觉变为可行）。</li>
 * </ul>
 *
 * <p>进入世界、重生或切换维度的第一 tick 只记录基线，不补报；否则“进游戏时正好是夜晚”
 * 会误发。已经在能睡状态时雷暴开始也不重复上报，因为睡眠能力没有发生 false -&gt; true。
 */
public final class SleepTracker {
    private static boolean lastCanSleep;
    private static ResourceLocation lastDimension;

    private SleepTracker() {
    }

    public static void onEndTick(Minecraft minecraft) {
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.player == null) {
            reset();
            return;
        }

        ResourceLocation dimension = level.dimension().location();
        boolean canSleep = canSleep(level);

        if (!dimension.equals(lastDimension)) {
            // 新维度 / 刚进世界：只建立基线，避免把“进入时已经能睡”当成一次状态变化。
            lastCanSleep = canSleep;
            lastDimension = dimension;
            return;
        }

        if (!lastCanSleep && canSleep) {
            Map<String, Object> data = new LinkedHashMap<>();
            // 不用 isThundering()：它按雷等级 > 0.9 判定，天气过渡时天空可能已经暗到
            // 能睡觉，但雷等级还没超过 0.9，会把雷暴误标成 night。雷等级只要大于 0
            // 就说明这次变暗有雷暴参与。
            data.put("reason", level.getThunderLevel(1.0F) > 0.0F ? "thunder" : "night");
            Events.report("can_sleep", data);
        }

        lastCanSleep = canSleep;
    }

    /** 当前维度 / 时间是否允许睡觉；与原版 1.21.1 的床判定一致。 */
    private static boolean canSleep(ClientLevel level) {
        return level.dimensionType().natural() && !isDay(level);
    }

    /**
     * 客户端版的 {@code Level#isDay()}。
     *
     * <p>1.21.1 的 {@code ClientLevel} 只在构造时调用一次 {@code updateSkyBrightness()}，
     * 之后 tick 里不再刷新私有的 {@code skyDarken} 字段，所以客户端直接调用
     * {@code level.isDay()} 会永远返回进入世界那一刻的结果：白天进游戏就永远“是白天”，
     * 夜里进游戏就永远“是夜晚”，{@code can_sleep} 因此永远不会在上游意义上触发。
     * 服务端 {@code ServerLevel} 每 tick 都会刷新该字段，所以床判定本身没问题。</p>
     *
     * <p>这里按 {@code Level#updateSkyBrightness()} 的同一公式，用客户端实时的时间/天气
     * 重新计算，得到与同 tick 服务端一致的结果。</p>
     */
    private static boolean isDay(ClientLevel level) {
        double rain = 1.0 - level.getRainLevel(1.0F) * 5.0F / 16.0F;
        double thunder = 1.0 - level.getThunderLevel(1.0F) * 5.0F / 16.0F;
        double sun = 0.5 + 2.0 * Mth.clamp(
                Math.cos(level.getTimeOfDay(1.0F) * (float) (Math.PI * 2)), -0.25, 0.25);
        int skyDarken = (int) ((1.0 - sun * rain * thunder) * 11.0);
        return skyDarken < 4;
    }

    private static void reset() {
        lastCanSleep = false;
        lastDimension = null;
    }
}
