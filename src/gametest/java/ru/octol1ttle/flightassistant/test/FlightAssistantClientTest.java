package ru.octol1ttle.flightassistant.test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.octol1ttle.flightassistant.api.ModuleController;
import ru.octol1ttle.flightassistant.api.util.event.FireworkBoostCallback;
import ru.octol1ttle.flightassistant.config.FAConfigScreen;
import ru.octol1ttle.flightassistant.impl.computer.ComputerHost;
import ru.octol1ttle.flightassistant.impl.computer.autoflight.FlightPlanComputer;
import ru.octol1ttle.flightassistant.impl.display.HudDisplayHost;
import ru.octol1ttle.flightassistant.screen.FlightAssistantSetupScreen;
import ru.octol1ttle.flightassistant.screen.autoflight.AutoFlightScreen;
import ru.octol1ttle.flightassistant.screen.fms.arrival.ArrivalScreen;
import ru.octol1ttle.flightassistant.screen.fms.departure.DepartureScreen;
import ru.octol1ttle.flightassistant.screen.fms.enroute.EnrouteScreen;
import ru.octol1ttle.flightassistant.screen.fms.enroute.EnrouteWaypointsList;
import ru.octol1ttle.flightassistant.screen.system.SystemManagementScreen;

/**
 * Opens every screen of the mod in a world, then flies with an elytra and firework rockets.
 * Screenshots end up in build/run/clientGameTest/screenshots for a visual check.
 */
public class FlightAssistantClientTest implements FabricClientGameTest {
    // The HUD waits for the world to load before it shows anything
    private static final int WORLD_LOAD_TICKS = 260;

    @Override
    public void runTest(ClientGameTestContext context) {
        AtomicInteger boosts = new AtomicInteger();
        FireworkBoostCallback.EVENT.register((rocket, shooter) -> boosts.incrementAndGet());

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getConnection().waitForChunksRender();
            testScreens(context);
            testFlight(context, singleplayer, boosts);
        }
    }

    private static void testScreens(ClientGameTestContext context) {
        context.runOnClient(client -> {
            List<FlightPlanComputer.EnrouteWaypoint> enroute = ComputerHost.INSTANCE.getPlan().getEnrouteData();
            enroute.add(new FlightPlanComputer.EnrouteWaypoint(500, 1000, 120, 30, FlightPlanComputer.EnrouteWaypoint.Active.TARGET, java.util.UUID.randomUUID()));
            enroute.add(new FlightPlanComputer.EnrouteWaypoint(-700, 2500, 140, 30, null, java.util.UUID.randomUUID()));
            EnrouteScreen.Companion.reload(enroute);
        });

        openScreen(context, "setup", parent -> parent);
        openScreen(context, "displays", parent -> new SystemManagementScreen(parent, Component.translatable("menu.flightassistant.system.manage_displays"), "menu.flightassistant.system.name.hud", HudDisplayHost.INSTANCE));
        openScreen(context, "computers", parent -> new SystemManagementScreen(parent, Component.translatable("menu.flightassistant.system.manage_computers"), "menu.flightassistant.system.name.computer", ComputerHost.INSTANCE));
        openScreen(context, "autoflight", AutoFlightScreen::new);
        openScreen(context, "departure", DepartureScreen::new);
        openScreen(context, "enroute", EnrouteScreen::new);
        // Hovering a waypoint adds its four buttons. Test screenshots are taken without the cursor, so check the state
        context.getInput().setCursorPos(400, 95);
        context.waitTicks(3);
        int children = context.computeOnClient(client -> client.gui.screen().children().stream()
                .filter(EnrouteWaypointsList.class::isInstance)
                .map(EnrouteWaypointsList.class::cast)
                .findFirst().orElseThrow()
                .children().getFirst().children().size());
        check(children == 8, "hovering a waypoint does not show its buttons");
        openScreen(context, "arrival", ArrivalScreen::new);
        openScreen(context, "config", parent -> FAConfigScreen.INSTANCE.generate(parent));
        context.setScreen(() -> null);

        context.runOnClient(client -> ComputerHost.INSTANCE.getPlan().getEnrouteData().clear());
    }

    private static void openScreen(ClientGameTestContext context, String name, Function<Screen, Screen> factory) {
        context.setScreen(() -> factory.apply(new FlightAssistantSetupScreen()));
        context.waitTicks(3);
        context.takeScreenshot("fa-screen-" + name);
    }

    private static void testFlight(ClientGameTestContext context, TestSingleplayerContext singleplayer, AtomicInteger boosts) {
        singleplayer.getServer().runCommand("gamemode survival @a");
        singleplayer.getServer().runCommand("item replace entity @a armor.chest with minecraft:elytra");
        singleplayer.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:firework_rocket 64");
        context.waitTicks(WORLD_LOAD_TICKS);
        context.takeScreenshot("fa-hud-ground");

        singleplayer.getServer().runCommand("tp @a 0 150 0 0 0");
        context.waitTicks(10);
        context.getInput().holdKeyFor(options -> options.keyJump, 3);
        context.waitFor(client -> client.player.isFallFlying());
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(20);
        context.takeScreenshot("fa-hud-flight");
        check(boosts.get() > 0, "the firework boost was not detected");
        checkModules(context);

        // Dive towards the ground to trigger the alerts and their sounds
        context.runOnClient(client -> client.player.setXRot(70.0f));
        context.waitTicks(40);
        context.takeScreenshot("fa-hud-dive");
        checkModules(context);
    }

    private static void checkModules(ClientGameTestContext context) {
        context.runOnClient(client -> {
            checkModules(HudDisplayHost.INSTANCE);
            checkModules(ComputerHost.INSTANCE);
        });
    }

    private static void checkModules(ModuleController<?> controller) {
        check(!controller.identifiers().isEmpty(), "no modules are registered");
        for (var id : controller.identifiers()) {
            check(!controller.isFaulted(id) && controller.isEnabled(id), id + " is faulted or disabled");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
