package io.github.dbdjb100cmyk.easykingdoms.client;

import com.google.gson.Gson;
import io.github.dbdjb100cmyk.easykingdoms.KingdomView;
import io.github.dbdjb100cmyk.easykingdoms.StatePayload;
import net.conczin.mca.client.gui.BlueprintScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Client side only: adds Claim and Kingdom buttons to MCA's Blueprint screen. */
public class EasyKingdomsClient implements ClientModInitializer {
    private static final Component CLAIM = Component.translatable("gui.mcaeasykingdoms.claim");
    private static final Component KINGDOM = Component.translatable("gui.mcaeasykingdoms.kingdom");
    private static final Component RANK_TAB = Component.translatable("gui.blueprint.rank");

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(StatePayload.TYPE, (payload, context) -> {
            KingdomView view = new Gson().fromJson(payload.json(), KingdomView.class);
            Minecraft client = context.client();
            // A refresh only updates a screen that is already open
            if (view.open || client.gui.screen() instanceof KingdomScreen) {
                client.gui.setScreen(new KingdomScreen(view));
            }
        });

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
        widgets.add(commandButton(client, screen, CLAIM, "kingdom claim", 58));
        widgets.add(commandButton(client, screen, KINGDOM, "kingdom open", 80));
    }

    private static Button commandButton(Minecraft client, Screen screen, Component label, String command, int y) {
        return Button.builder(label, button -> {
            if (client.player == null) return;
            client.player.connection.sendCommand(command);
            client.gui.setScreen(null); // close, so the answer is visible in chat
        }).bounds(screen.width / 2 - 180, screen.height / 2 + y, 80, 20).build();
    }
}
