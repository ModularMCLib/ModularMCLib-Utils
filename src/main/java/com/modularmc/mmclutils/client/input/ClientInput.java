package com.modularmc.mmclutils.client.input;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.input.InputQuirks;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLMouse;
import org.lwjgl.sdl.SDLScancode;

/** 在客户端线程读取键盘和鼠标的当前状态。 */
public final class ClientInput {

    /** 表示物理 Ctrl 修饰键的位。 */
    public static final int CONTROL = 1;
    /** 表示 Shift 修饰键的位。 */
    public static final int SHIFT = 2;
    /** 表示 Alt 或 Option 修饰键的位。 */
    public static final int ALT = 4;
    /** 表示使用 Command 的平台上的命令修饰位。 */
    public static final int COMMAND = 8;
    /** 本库识别的全部修饰位。 */
    public static final int ALL_MODIFIERS = CONTROL | SHIFT | ALT | COMMAND;

    private ClientInput() {}

    /** 读取当前按下的全部修饰键并组成位掩码。请在客户端线程调用。 */
    public static int modifiers() {
        return (KeyModifier.CONTROL.isActive(KeyConflictContext.UNIVERSAL) ? CONTROL : 0) | (KeyModifier.SHIFT.isActive(KeyConflictContext.UNIVERSAL) ? SHIFT : 0) | (KeyModifier.ALT.isActive(KeyConflictContext.UNIVERSAL) ? ALT : 0) | (InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY && KeyModifier.CONTROL_OR_COMMAND.isActive(KeyConflictContext.UNIVERSAL) ? COMMAND : 0);
    }

    /** 将 NeoForge 修饰键转换成当前平台的掩码位。无修饰键则返回零。 */
    public static int modifierBit(KeyModifier modifier) {
        return switch (modifier) {
            case CONTROL -> CONTROL;
            case CONTROL_OR_COMMAND -> InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY ? COMMAND : CONTROL;
            case SHIFT -> SHIFT;
            case ALT -> ALT;
            case NONE -> 0;
        };
    }

    /** 把输入键转换成对应修饰位。普通输入键或不受支持的 Command 键返回零。 */
    public static int keyModifierBit(InputConstants.Key key) {
        return key.getType() == InputConstants.Type.MOUSE ? 0 : modifierBit(KeyModifier.getKeyModifier(key));
    }

    /** 优先使用当前输入事件，否则在窗口有焦点时读取 SDL 键盘或鼠标状态。 */
    public static boolean mainKeyDown(Window window, KeyMapping mapping, InputConstants.@Nullable Key changed, boolean down) {
        if (mapping.isUnbound()) return false;
        InputConstants.Key key = mapping.getKey();
        if (key.equals(changed)) return down;
        if (!window.isFocused()) return false;
        int code = key.getValue();
        return switch (key.getType()) {
            case KEYBOARD -> code > 0 && code < SDLScancode.SDL_SCANCODE_COUNT && InputConstants.isKeyDown(code);
            case MOUSE -> code > 0 && code <= Integer.SIZE && (SDLMouse.SDL_GetMouseState(null, null) & (1 << (code - 1))) != 0;
        };
    }
}
