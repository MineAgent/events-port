// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (C) 2026 MineAgent

package com.mineagent.mcevent.mixin;

import com.mineagent.mcevent.ChatTracker;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 所有进入聊天 HUD 的消息（玩家聊天、指令反馈、系统提示、模组输出）都会汇聚到
 * ChatComponent#addMessage。
 *
 * <p>1.21.1 的签名是 {@code addMessage(Component, MessageSignature, GuiMessageTag)}，
 * 单参数 {@code addMessage(Component)} 也委托给它，所以只挂 3 参版本即可覆盖全部消息
 * （26.3 多出的 {@code GuiMessageSource} 参数在 1.21.1 不存在）。
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
    @Inject(
            method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;"
                    + "Lnet/minecraft/client/GuiMessageTag;)V",
            at = @At("HEAD"))
    private void mcevent$onChat(Component content, MessageSignature signature, GuiMessageTag tag,
                                CallbackInfo callbackInfo) {
        ChatTracker.onChat(content, Minecraft.getInstance());
    }
}
