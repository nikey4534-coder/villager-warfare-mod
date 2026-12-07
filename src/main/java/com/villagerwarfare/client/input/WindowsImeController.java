package com.villagerwarfare.client.input;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.config.ModClientConfig;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFWNativeWin32;

/**
 * Automatically detaches Windows IME during gameplay so movement/action keys (WASD, Shift, R, E)
 * are never swallowed by Chinese IMEs, and restores IME whenever chat or an active text input box is open.
 */
public final class WindowsImeController {
    private static final int IACE_DEFAULT = 0x0010;
    private static final int MAX_WIDGET_DEPTH = 6;

    private static volatile boolean nativeFailed = false;
    private static long lastHwnd = 0L;
    @Nullable
    private static Boolean lastImeEnabled = null;

    private interface Imm32 extends Library {
        Imm32 INSTANCE = Native.load("imm32", Imm32.class);

        boolean ImmAssociateContextEx(Pointer hWnd, Pointer hIMC, int dwFlags);
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        if (nativeFailed || Util.getPlatform() != Util.OS.WINDOWS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow() == null) {
            return;
        }
        long glfwWindow = mc.getWindow().getWindow();
        if (glfwWindow == 0L) {
            return;
        }

        boolean desiredEnabled = !ModClientConfig.AUTO_MANAGE_CHINESE_IME.get() || shouldEnableIme(mc.screen);
        try {
            long hwnd = GLFWNativeWin32.glfwGetWin32Window(glfwWindow);
            if (hwnd == 0L) {
                return;
            }
            if (hwnd == lastHwnd && lastImeEnabled != null && lastImeEnabled == desiredEnabled) {
                return;
            }
            Imm32.INSTANCE.ImmAssociateContextEx(
                    Pointer.createConstant(hwnd),
                    Pointer.NULL,
                    desiredEnabled ? IACE_DEFAULT : 0
            );
            lastHwnd = hwnd;
            lastImeEnabled = desiredEnabled;
        } catch (Throwable t) {
            nativeFailed = true;
            VillagerWarfareMod.LOGGER.warn("Failed to manage Windows IME via imm32; disabling automatic IME switching.", t);
        }
    }

    private static boolean shouldEnableIme(@Nullable Screen screen) {
        if (screen == null) {
            return false;
        }
        if (screen instanceof ChatScreen
                || screen instanceof AbstractSignEditScreen
                || screen instanceof BookEditScreen
                || screen instanceof AbstractCommandBlockEditScreen) {
            return true;
        }
        return hasActiveTextWidget(screen, 0);
    }

    private static boolean hasActiveTextWidget(ContainerEventHandler container, int depth) {
        if (depth >= MAX_WIDGET_DEPTH) {
            return false;
        }
        GuiEventListener focused = container.getFocused();
        if (isActiveTextListener(focused, depth)) {
            return true;
        }
        for (GuiEventListener child : container.children()) {
            if (child != focused && isActiveTextListener(child, depth)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isActiveTextListener(@Nullable GuiEventListener listener, int depth) {
        if (listener == null) {
            return false;
        }
        if (listener instanceof EditBox editBox && editBox.canConsumeInput()) {
            return true;
        }
        if (listener instanceof MultiLineEditBox multiLine && multiLine.isFocused() && multiLine.visible) {
            return true;
        }
        if (listener instanceof ContainerEventHandler nested) {
            return hasActiveTextWidget(nested, depth + 1);
        }
        return false;
    }

    private WindowsImeController() {
    }
}
