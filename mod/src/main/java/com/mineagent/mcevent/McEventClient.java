// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (C) 2026 MineAgent

package com.mineagent.mcevent;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * NeoForge 客户端入口：初始化上报线程，并按需接入 Baritone / MGHttpdProvider。
 *
 * <p>两个可选依赖都用 {@link ModList#isLoaded(String)} 在运行时探测，没装时对应的类完全不会
 * 被加载，游戏照常启动。每 tick 的跟踪逻辑由 {@code MinecraftMixin} 在
 * {@code Minecraft#tick()} 末尾驱动。
 */
@Mod(value = "mc_event", dist = Dist.CLIENT)
public final class McEventClient {
    /**
     * NeoForge 21.1.268 的 loader 只接受 {@code ^[a-z][a-z0-9_]{1,63}$}，连字符非法，
     * 因此内部 modId 用 {@code mc_event}（上游 Fabric 的历史 id 是 {@code mc-event}）。
     */
    public static final String MOD_ID = "mc_event";

    private static final Logger LOGGER = LoggerFactory.getLogger("mc-event");

    private static boolean baritoneAvailable;

    public McEventClient() {
        Reporter.init();

        if (ModList.get().isLoaded("baritone")) {
            try {
                BaritoneHook.init();
                baritoneAvailable = true;
                LOGGER.info("mc-event: 已接入 Baritone 任务结束事件");
            } catch (Throwable throwable) {
                LOGGER.warn("mc-event: 接入 Baritone 失败，忽略该事件", throwable);
            }
        } else {
            LOGGER.info("mc-event: 未安装 Baritone，跳过任务结束事件");
        }

        if (ModList.get().isLoaded("httpdprovider")) {
            try {
                EventHttpHook.register();
                LOGGER.info("mc-event: 已挂载 /evt 事件目录");
            } catch (Throwable throwable) {
                LOGGER.warn("mc-event: 挂载 /evt 失败，忽略该端点", throwable);
            }
        } else {
            LOGGER.info("mc-event: 未安装 MGHttpdProvider，跳过 /evt 事件目录");
        }
    }

    /** 每个客户端 tick 调用；没装 Baritone 时不会加载 BaritoneHook。 */
    public static void tickBaritone() {
        if (baritoneAvailable) {
            BaritoneHook.onEndTick();
        }
    }
}
