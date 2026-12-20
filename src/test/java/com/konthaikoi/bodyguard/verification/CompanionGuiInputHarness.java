package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source regression gate for inventory-key closing versus focused text input. */
public final class CompanionGuiInputHarness {
    private CompanionGuiInputHarness() {}

    public static void main(String[] args) throws IOException {
        String source = Files.readString(Path.of("src", "main", "java", "com", "konthaikoi",
                "bodyguard", "client", "CompanionScreen.java"), StandardCharsets.UTF_8);
        int start = source.indexOf("public boolean keyPressed(int keyCode, int scanCode, int modifiers)");
        int end = source.indexOf("public void removed()", start);
        if (start < 0 || end < 0) {
            throw new AssertionError("CompanionScreen must define keyPressed and removed methods.");
        }
        String method = source.substring(start, end);

        require(method, "getFocused() instanceof EditBox editBox && editBox.isFocused()",
                "detect focused edit-box typing");
        require(method, "if (!typing && minecraft != null", "do not close while typing");
        require(method, "minecraft.options.keyInventory.matches(keyCode, scanCode)",
                "respect the user's configured inventory key");
        require(method, "onClose();", "close the screen when inventory key is pressed outside text input");
        require(method, "return true;", "consume the inventory close key");
        require(method, "return super.keyPressed(keyCode, scanCode, modifiers);",
                "delegate ordinary keys to the focused widget");
        forbid(method, "GLFW.GLFW_KEY_E", "hard-coded E key that ignores user key bindings");

        System.out.println("CompanionGuiInputHarness: configured inventory key and focused text input gates passed.");
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
