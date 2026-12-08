// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (C) 2026 MineAgent

package com.mineagent.mcevent;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Baritone 任务结束事件。
 *
 * <p>只在确认装了 Baritone（mod id {@code baritone}）之后才会加载本类，没装时不会触发
 * 任何 Baritone 类。
 *
 * <p>检测方式是每 tick 看 {@code IPathingBehavior#getGoal()}：任务进行时它非空，任务结束
 * （到达、被取消、计算失败）后被 Baritone 清空。清空后延迟 2 tick 再判定，避免任务切换
 * 的瞬间误报。用末态目标是否包含玩家所在方块区分「完成」和「被取消」。
 *
 * <p><b>为什么用反射</b>：随仓库提供的 {@code libs/baritone-api-fabric-1.19.0.jar} 是
 * Fabric / Minecraft 1.19 的构建，只有 {@code baritone.api} 部分的类型名与官方名一致，
 * 其内部实现类（{@code baritone.a} 等）是按 1.19 混淆名编译的，不能放进 NeoForge 1.21.1
 * 的 mods/ 运行。NeoForge 的 Baritone 构建版本较新，无法在本地核对它的 API 二进制兼容性，
 * 因此这里不静态链接 Baritone 类型，只按 Baritone 长期稳定的 API 形状反射调用
 * （{@code BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().getGoal()}、
 * {@code Goal#isInGoal(BlockPos)}）。这样即使装了不同版本的 Baritone，最坏也只是本事件
 * 初始化失败并打一条 warn，不会让游戏崩溃。
 */
final class BaritoneHook {
    private static final int IDLE_TICKS_BEFORE_END = 2;

    private static final Logger LOGGER = LoggerFactory.getLogger("mc-event");

    private static Method getGoal;
    private static Method isInGoal;
    private static Object pathingBehavior;

    private static Object activeGoal;
    private static int idleTicks;

    private BaritoneHook() {
    }

    static void init() throws ReflectiveOperationException {
        ClassLoader loader = BaritoneHook.class.getClassLoader();

        Object provider = Class.forName("baritone.api.BaritoneAPI", true, loader)
                .getMethod("getProvider")
                .invoke(null);
        Object baritone = Class.forName("baritone.api.IBaritoneProvider", false, loader)
                .getMethod("getPrimaryBaritone")
                .invoke(provider);
        Object pathing = Class.forName("baritone.api.IBaritone", false, loader)
                .getMethod("getPathingBehavior")
                .invoke(baritone);

        getGoal = Class.forName("baritone.api.behavior.IPathingBehavior", false, loader)
                .getMethod("getGoal");
        // 1.19+ 的 Goal 接口自带默认方法 isInGoal(BlockPos)。
        isInGoal = Class.forName("baritone.api.pathing.goals.Goal", false, loader)
                .getMethod("isInGoal", BlockPos.class);

        pathingBehavior = pathing;
    }

    static void onEndTick() {
        if (pathingBehavior == null) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) {
            activeGoal = null;
            idleTicks = 0;
            return;
        }
        if (!minecraft.isSameThread()) {
            return;
        }

        try {
            Object goal = getGoal.invoke(pathingBehavior);
            if (goal != null) {
                activeGoal = goal;
                idleTicks = 0;
                return;
            }

            if (activeGoal == null) {
                return;
            }
            if (++idleTicks < IDLE_TICKS_BEFORE_END) {
                return;
            }

            boolean completed = Boolean.TRUE.equals(isInGoal.invoke(activeGoal, player.blockPosition()));
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("result", completed ? "completed" : "canceled");
            data.put("goal", activeGoal.toString());
            Events.report("baritone_task_end", data);

            activeGoal = null;
            idleTicks = 0;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            // 反射失败（Baritone 版本不兼容等）时停用该事件，避免每 tick 刷异常。
            pathingBehavior = null;
            activeGoal = null;
            LOGGER.warn("mc-event: 读取 Baritone 状态失败，停用任务结束事件", exception);
        }
    }
}
