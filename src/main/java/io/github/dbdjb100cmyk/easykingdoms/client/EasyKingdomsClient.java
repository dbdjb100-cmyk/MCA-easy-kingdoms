package io.github.dbdjb100cmyk.easykingdoms.client;

import net.conczin.mca.client.gui.BlueprintScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Client side only: adds a Claim button to MCA's Blueprint screen. */
public class EasyKingdomsClient implements ClientModInitializer {
    private static final Component CLAIM = Component.translatable("gui.mcaeasykingdoms.claim");
    private static final Component RANK_TAB = Component.translatable("gui.blueprint.rank");

    @Override
    public void onInitializeClient() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof BlueprintScreen) {
                // MCA rebuilds its buttons on every tab change, so check again after each tick
                ScreenEvents.afterTick(screen).register(current -> addClaimButton(client, current));
            }
        });
    }

    private static void addClaimButton(Minecraft client, Screen screen) {
        var widgets = Screens.getWidgets(screen);
        boolean hasTabs = widgets.stream().anyMatch(w -> w.getMessage().equals(RANK_TAB));
        boolean hasClaim = widgets.stream().anyMatch(w -> w.getMessage().equals(CLAIM));
        if (!hasTabs || hasClaim) return;

        // Right below MCA's five tab buttons
        widgets.add(Button.builder(CLAIM, button -> {
            if (client.player == null) return;
            client.player.connection.sendCommand("kingdom claim");
            client.gui.setScreen(null); // close, so the answer is visible in chat
        }).bounds(screen.width / 2 - 180, screen.height / 2 + 58, 80, 20).build());
    }
}
