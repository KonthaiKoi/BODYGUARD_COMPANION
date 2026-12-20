package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Regression guard for inventory-key close behavior and text-field focus safety. */
public final class CompanionGuiInputHarness {
    private static final Path SCREEN = Path.of("src", "main", "java", "com", "konthaikoi",
            "bodyguard", "client", "CompanionScreen.java");

    private CompanionGuiInputHarness() {}

    public static void main(String[] args) throws IOException {
        if (!Files.isRegularFile(SCREEN)) {
            throw new IOException("Cannot locate CompanionScreen.java");
        }
        String source = Files.readString(SCREEN, StandardCharsets.UTF_8);
        require(source, "getFocused() instanceof EditBox editBox && editBox.isFocused()",
                "focused text field must protect typed inventory-key characters");
        require(source, "minecraft.options.keyInventory.matches(keyCode, scanCode)",
                "close key must follow the user's configured inventory binding");
        require(source, "if (!typing && minecraft != null", "only close when no text field is focused");
        require(source, "itemSearchInput = null;", "release the item search widget on screen teardown");
        System.out.println("CompanionGuiInputHarness: inventory-key close and text-field focus guards verified.");
    }

    private static void require(String source, String fragment, String message) {
        if (!source.contains(fragment)) throw new AssertionError("GUI input regression: " + message);
    }
}
