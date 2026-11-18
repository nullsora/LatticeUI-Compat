package com.nullsora.latticeui_compat.integration.jei.visibility;

import java.util.List;
import java.util.function.Function;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Early selection must depend only on Java, loader metadata and unlinked ASM class bytes. */
public final class JeiVisibilityContract {
    public static final String VERSION = "19.69.0.456";
    public static final String RIGHT = "mezz/jei/gui/overlay/IngredientListOverlay";
    public static final String LEFT = "mezz/jei/gui/overlay/bookmarks/BookmarkOverlay";
    public static final String GUI = "mezz/jei/gui/events/GuiEventHandler";
    public static final String INPUT = "mezz/jei/gui/input/ClientInputHandler";
    public static final String EVENTS = "mezz/jei/gui/startup/JeiEventHandlers";
    public static final String SCREEN = "Lnet/minecraft/client/gui/screens/Screen;";
    public static final String PROPERTIES = "Lmezz/jei/api/gui/handlers/IGuiProperties;";
    public static final String GETTER = "(Lmezz/jei/api/runtime/IScreenHelper;" + SCREEN + ")" + PROPERTIES;
    public static final String FRAME = "(" + SCREEN + PROPERTIES + ")V";
    public static final String CONSTRUCTOR = "(L" + GUI + ";L" + INPUT + ";Lmezz/jei/gui/startup/ResourceReloadHandler;)V";
    public static final String UPDATER = "mezz/jei/gui/overlay/IScreenPropertiesUpdater";
    public static final String UPDATE = "(" + PROPERTIES + ")L" + UPDATER + ";";
    public static final String HOOKS = "com/nullsora/latticeui_compat/integration/jei/visibility/JeiVisibilityHooks";
    public static final List<String> TARGETS = List.of(RIGHT, LEFT, GUI, INPUT, EVENTS);
    public static final List<String> MIXINS = List.of("JeiIngredientOverlayMixin", "JeiBookmarkOverlayMixin",
        "JeiGuiEventHandlerMixin", "JeiClientInputHandlerMixin", "JeiEventHandlersMixin");
    private static final List<String> SUPPORT = List.of("mezz/jei/gui/input/GuiInputController",
        "mezz/jei/gui/input/GuiInputController$MouseCapture", "mezz/jei/gui/overlay/bookmarks/BookmarkDragManager",
        "mezz/jei/gui/overlay/bookmarks/BookmarkPreviewTooltipController", "mezz/jei/gui/ghost/GhostIngredientDragManager",
        "mezz/jei/gui/overlay/ingredients/IngredientGridWithNavigation",
        "mezz/jei/gui/overlay/bookmarks/history/LookupHistoryOverlay", "mezz/jei/common/Internal");
    private JeiVisibilityContract() {}
    public static boolean eligible(boolean client, String version, Function<String, byte[]> bytes) {
        if (!client || !VERSION.equals(version)) return false;
        try {
            for (String name : TARGETS) if (!originalNamed(name, bytes.apply(name))) return false;
            for (String name : SUPPORT) if (!originalNamed(name, bytes.apply(name))) return false;
            return true;
        } catch (RuntimeException | LinkageError failure) { return false; }
    }

    private static boolean originalNamed(String name, byte[] bytes) {
        ClassNode node = read(bytes);
        return name.equals(node.name) && validOriginal(node);
    }

    public static ClassNode read(byte[] bytes) {
        if (bytes == null) throw new IllegalArgumentException("Missing JEI class bytes");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static boolean field(ClassNode node, String name, String descriptor) {
        return node.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(descriptor) && (f.access & Opcodes.ACC_STATIC) == 0);
    }
    public static MethodNode method(ClassNode node, String name, String descriptor) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).findFirst().orElse(null);
    }
    private static boolean instance(ClassNode node, String name, String descriptor) {
        MethodNode m = method(node, name, descriptor);
        return m != null && (m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) == 0;
    }
    public static int calls(MethodNode method, String owner, String name, String descriptor) {
        if (method == null) return 0;
        int count = 0;
        for (var insn : method.instructions) if (insn instanceof MethodInsnNode call && call.owner.equals(owner)
            && call.name.equals(name) && (descriptor == null || call.desc.equals(descriptor))) count++;
        return count;
    }

    public static boolean validOriginal(ClassNode n) {
        if (n == null) return false;
        if (RIGHT.equals(n.name) || LEFT.equals(n.name)) {
            MethodNode getter = method(n, "lambda$new$0", GETTER);
            if (getter == null || (getter.access & Opcodes.ACC_STATIC) == 0 ||
                calls(getter, "mezz/jei/api/runtime/IScreenHelper", "getGuiProperties", "(" + SCREEN + ")Ljava/util/Optional;") != 1 ||
                !instance(n, "getScreenPropertiesUpdater", "()L" + UPDATER + ";") ||
                !field(n, "lookupHistoryOverlay", "Lmezz/jei/gui/overlay/bookmarks/history/LookupHistoryOverlay;")) return false;
            if (RIGHT.equals(n.name)) return field(n, "contents", "Lmezz/jei/gui/overlay/ingredients/IIngredientListOverlayContents;");
            return field(n, "contents", "Lmezz/jei/gui/overlay/ingredients/IngredientGridWithNavigation;") &&
                field(n, "bookmarkDragManager", "Lmezz/jei/gui/overlay/bookmarks/BookmarkDragManager;") &&
                field(n, "previewTooltipController", "Lmezz/jei/gui/overlay/bookmarks/BookmarkPreviewTooltipController;");
        }
        if (GUI.equals(n.name)) return instance(n, "updateOverlayProperties", FRAME) &&
            sharedPropertiesSlot(method(n, "updateOverlayProperties", FRAME)) &&
            field(n, "ingredientListOverlay", "L" + RIGHT + ";") && field(n, "bookmarkOverlay", "L" + LEFT + ";");
        if (INPUT.equals(n.name)) return instance(n, "onGuiChanged", "()V") &&
            calls(method(n, "onGuiChanged", "()V"), "mezz/jei/gui/input/GuiInputController", "screenChanged", "()V") == 1;
        if (EVENTS.equals(n.name)) return instance(n, "<init>", CONSTRUCTOR);
        return switch (n.name) {
            case "mezz/jei/gui/input/GuiInputController" -> instance(n, "screenChanged", "()V") &&
                field(n, "captures", "Ljava/util/Map;") && calls(method(n, "screenChanged", "()V"),
                    "mezz/jei/gui/input/ITextInputHandler", "clearFocus", "()V") == 1;
            case "mezz/jei/gui/input/GuiInputController$MouseCapture" -> instance(n, "cancel", "()V") &&
                calls(method(n, "cancel", "()V"), "mezz/jei/common/input/interaction/IInputInteraction", "cancel", "()V") == 2;
            case "mezz/jei/gui/overlay/bookmarks/BookmarkDragManager" -> instance(n, "stopDrag", "()V");
            case "mezz/jei/gui/overlay/bookmarks/BookmarkPreviewTooltipController" -> instance(n, "hide", "()V");
            case "mezz/jei/gui/ghost/GhostIngredientDragManager" -> instance(n, "stopDrag", "()V") &&
                field(n, "ghostIngredientsReturning", "Ljava/util/List;");
            case "mezz/jei/gui/overlay/ingredients/IngredientGridWithNavigation" ->
                field(n, "ghostIngredientDragManager", "Lmezz/jei/gui/ghost/GhostIngredientDragManager;");
            case "mezz/jei/gui/overlay/bookmarks/history/LookupHistoryOverlay" ->
                field(n, "contents", "Lmezz/jei/gui/overlay/ingredients/IngredientGridWithNavigation;");
            case "mezz/jei/common/Internal" -> method(n, "registerRuntimeListenerRemoval", "(Ljava/lang/Runnable;)V") != null;
            default -> false;
        };
    }

    /** Verify inserted call edges, not merely merged handler names or an original jar hash. */
    public static boolean validWoven(ClassNode node) {
        if (!validOriginal(node)) return false;
        String callback = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
        String object = "Ljava/lang/Object;";
        if (RIGHT.equals(node.name) || LEFT.equals(node.name)) {
            return hookPosition(node, method(node, "lambda$new$0", GETTER), "getter",
                "(Lmezz/jei/api/runtime/IScreenHelper;" + SCREEN + PROPERTIES + "I)" + PROPERTIES,
                "(Lmezz/jei/api/runtime/IScreenHelper;" + SCREEN + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V",
                RIGHT.equals(node.name) ? 0 : 1) >= 0;
        }
        if (GUI.equals(node.name)) {
            MethodNode frame = method(node, "updateOverlayProperties", FRAME);
            int filter = hookPosition(node, frame, "frameProperties", "(" + object + SCREEN + PROPERTIES + ")" + PROPERTIES,
                "(" + PROPERTIES + SCREEN + PROPERTIES + ")" + PROPERTIES, -1);
            int end = hookPosition(node, frame, "endFrame", "(" + object + SCREEN + ")V", "(" + SCREEN + PROPERTIES + callback + ")V", -1);
            if (filter < 0) return false;
            AbstractInsnNode store = nextCode(frame.instructions.get(filter));
            if (!(store instanceof VarInsnNode stored) || stored.getOpcode() != Opcodes.ASTORE || stored.var != 2) return false;
            int writes = 0;
            for (var instruction : frame.instructions) {
                if (instruction instanceof VarInsnNode variable && variable.getOpcode() == Opcodes.ASTORE && variable.var == 2) writes++;
                if (instruction instanceof MethodInsnNode call && call.owner.equals(UPDATER) && call.name.equals("updateGuiProperties") && call.desc.equals(UPDATE)) {
                    int consumer = frame.instructions.indexOf(call);
                    if (consumer <= frame.instructions.indexOf(store) || consumer >= end) return false;
                }
            }
            return writes == 1;
        }
        if (INPUT.equals(node.name)) return hookPosition(node, method(node, "onGuiChanged", "()V"),
            "nativeScreenChanged", "(" + object + ")V", "(" + callback + ")V", -1) >= 0;
        if (EVENTS.equals(node.name)) return hookPosition(node, method(node, "<init>", CONSTRUCTOR), "bind",
            "(L" + GUI + ";L" + INPUT + ";)V", CONSTRUCTOR.substring(0, CONSTRUCTOR.length() - 2) + callback + ")V", -1) >= 0;
        return false;
    }

    private static int hookPosition(ClassNode node, MethodNode target, String hook, String descriptor, String handlerDescriptor, int side) {
        if (target == null) return -1;
        int found = -1;
        for (var insn : target.instructions) if (insn instanceof MethodInsnNode call && call.owner.equals(node.name)) {
            MethodNode handler = method(node, call.name, call.desc);
            if (handler == null || !handler.desc.equals(handlerDescriptor) ||
                (handler.access & Opcodes.ACC_STATIC) != (target.access & Opcodes.ACC_STATIC)) continue;
            if (calls(handler, HOOKS, hook, descriptor) != 1 || calls(handler, HOOKS, hook, null) != 1) continue;
            boolean correctSide = side < 0;
            if (side >= 0) for (var body : handler.instructions) if (body instanceof MethodInsnNode invoke &&
                invoke.owner.equals(HOOKS) && invoke.name.equals(hook) && invoke.desc.equals(descriptor)) {
                AbstractInsnNode previous = previousCode(body);
                correctSide = previous != null && previous.getOpcode() == Opcodes.ICONST_0 + side;
            }
            if (correctSide) {
                if (found >= 0) return -1;
                found = target.instructions.indexOf(call);
            }
        }
        return found;
    }

    private static boolean sharedPropertiesSlot(MethodNode frame) {
        if (frame == null) return false;
        int updates = 0;
        for (var instruction : frame.instructions) if (instruction instanceof MethodInsnNode call &&
            call.owner.equals(UPDATER) && call.name.equals("updateGuiProperties") && call.desc.equals(UPDATE)) {
            if (!(previousCode(call) instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD || load.var != 2) return false;
            updates++;
        }
        return updates == 2;
    }
    private static AbstractInsnNode previousCode(AbstractInsnNode node) {
        do { node = node.getPrevious(); } while (node != null && node.getOpcode() < 0);
        return node;
    }
    private static AbstractInsnNode nextCode(AbstractInsnNode node) {
        do { node = node.getNext(); } while (node != null && node.getOpcode() < 0);
        return node;
    }
}
