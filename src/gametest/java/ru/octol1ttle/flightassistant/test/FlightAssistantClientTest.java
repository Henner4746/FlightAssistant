package ru.octol1ttle.flightassistant.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import kotlinx.serialization.json.Json;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.octol1ttle.flightassistant.api.ModuleController;
import ru.octol1ttle.flightassistant.api.util.event.FireworkBoostCallback;
import ru.octol1ttle.flightassistant.config.FAConfigScreen;
import ru.octol1ttle.flightassistant.impl.computer.ComputerHost;
import ru.octol1ttle.flightassistant.impl.computer.autoflight.AutoFlightComputer;
import ru.octol1ttle.flightassistant.impl.computer.autoflight.FlightPlanComputer;
import ru.octol1ttle.flightassistant.impl.computer.autoflight.modes.HeadingLateralMode;
import ru.octol1ttle.flightassistant.impl.computer.autoflight.modes.SelectedAltitudeVerticalMode;
import ru.octol1ttle.flightassistant.impl.computer.autoflight.modes.SpeedThrustMode;
import ru.octol1ttle.flightassistant.impl.display.HudDisplayHost;
import ru.octol1ttle.flightassistant.screen.FlightAssistantSetupScreen;
import ru.octol1ttle.flightassistant.screen.autoflight.AutoFlightScreen;
import ru.octol1ttle.flightassistant.screen.fms.arrival.ArrivalScreen;
import ru.octol1ttle.flightassistant.screen.fms.departure.DepartureScreen;
import ru.octol1ttle.flightassistant.screen.fms.enroute.EnrouteScreen;
import ru.octol1ttle.flightassistant.screen.fms.enroute.EnrouteWaypointsList;
import ru.octol1ttle.flightassistant.screen.system.SystemManagementScreen;

/**
 * Opens every screen of the mod in a world, saves and loads a flight plan, then flies with an elytra and firework
 * rockets, first by hand and then with the autopilot.
 * Screenshots end up in build/run/clientGameTest/screenshots for a visual check.
 */
public class FlightAssistantClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("FlightAssistant test");
    // The HUD waits for the world to load before it shows anything
    private static final int WORLD_LOAD_TICKS = 260;

    @Override
    public void runTest(ClientGameTestContext context) {
        AtomicInteger boosts = new AtomicInteger();
        FireworkBoostCallback.EVENT.register((rocket, shooter) -> boosts.incrementAndGet());

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getConnection().waitForChunksRender();
            testScreens(context);
            testFlightPlan(context);
            testFlight(context, singleplayer, boosts);
            testAutopilot(context, singleplayer);
        }
    }

    private static void testScreens(ClientGameTestContext context) {
        context.runOnClient(client -> {
            List<FlightPlanComputer.EnrouteWaypoint> enroute = ComputerHost.INSTANCE.getPlan().getEnrouteData();
            enroute.add(new FlightPlanComputer.EnrouteWaypoint(500, 1000, 120, 30, FlightPlanComputer.EnrouteWaypoint.Active.TARGET, UUID.randomUUID()));
            enroute.add(new FlightPlanComputer.EnrouteWaypoint(-700, 2500, 140, 30, null, UUID.randomUUID()));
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

    private static void testFlightPlan(ClientGameTestContext context) {
        FlightPlanComputer.DepartureData departure = new FlightPlanComputer.DepartureData(10, -20, 64, 0.53f);
        FlightPlanComputer.ArrivalData arrival = new FlightPlanComputer.ArrivalData(3000, -4000, 70, 0.25f, 90, FlightPlanComputer.ArrivalData.MinimumsType.RELATIVE, 150, 1);
        context.runOnClient(client -> {
            FlightPlanComputer plan = ComputerHost.INSTANCE.getPlan();
            plan.setDepartureData(departure);
            plan.getEnrouteData().clear();
            plan.getEnrouteData().add(new FlightPlanComputer.EnrouteWaypoint(500, 1000, 120, 30, null, UUID.randomUUID()));
            plan.getEnrouteData().add(new FlightPlanComputer.EnrouteWaypoint(-700, 2500, 140, 25, null, UUID.randomUUID()));
            plan.setArrivalData(arrival);
        });
        String saved = context.computeOnClient(client -> encodePlan());

        // Same format as the buttons use, without the file dialog
        context.runOnClient(client -> {
            clearPlan();
            check(!encodePlan().equals(saved), "the flight plan was not cleared");
            ComputerHost.INSTANCE.getPlan().load(Json.Default.decodeFromString(FlightPlanComputer.FlightPlan.Companion.serializer(), saved));
            check(encodePlan().equals(saved), "the flight plan changed after encoding and decoding");
        });

        // The buttons open a system file dialog, so they need a stand-in for zenity that answers with the suggested file
        if (System.getenv("FA_TEST_FILE_DIALOG") != null) {
            Path file = FlightAssistantSetupScreen.Companion.getPLANS_PATH().resolve("flight_plan.json");
            context.setScreen(FlightAssistantSetupScreen::new);
            context.waitTick();
            context.clickScreenButton("menu.flightassistant.fms.save");
            context.waitFor(client -> Files.isRegularFile(file));
            context.waitTicks(2);
            context.runOnClient(client -> {
                check(readFile(file).equals(saved), "the saved file does not match the flight plan");
                clearPlan();
            });
            context.clickScreenButton("menu.flightassistant.fms.load");
            context.waitFor(client -> encodePlan().equals(saved));
            LOGGER.info("Saved and loaded {}", saved);
        }

        // Closing a screen writes its fields back into the plan
        context.runOnClient(client -> {
            DepartureScreen.Companion.reload(departure);
            ArrivalScreen.Companion.reload(arrival);
        });
        openScreen(context, "departure-loaded", DepartureScreen::new);
        context.runOnClient(client -> client.gui.screen().onClose());
        openScreen(context, "arrival-loaded", ArrivalScreen::new);
        context.runOnClient(client -> client.gui.screen().onClose());
        context.setScreen(() -> null);
        String afterScreens = context.computeOnClient(client -> encodePlan());
        check(afterScreens.equals(saved), "opening and closing the screens changed the flight plan from " + saved + " to " + afterScreens);

        context.runOnClient(client -> clearPlan());
    }

    private static String encodePlan() {
        return Json.Default.encodeToString(FlightPlanComputer.FlightPlan.Companion.serializer(), new FlightPlanComputer.FlightPlan(ComputerHost.INSTANCE.getPlan()));
    }

    private static String readFile(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void clearPlan() {
        FlightPlanComputer plan = ComputerHost.INSTANCE.getPlan();
        plan.setDepartureData(new FlightPlanComputer.DepartureData());
        plan.getEnrouteData().clear();
        plan.setArrivalData(new FlightPlanComputer.ArrivalData());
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

    private static void testAutopilot(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runCommand("tp @a 0 150 0 0 0");
        context.waitTicks(10);
        if (!context.computeOnClient(client -> client.player.isFallFlying())) {
            context.getInput().holdKeyFor(options -> options.keyJump, 3);
            context.waitFor(client -> client.player.isFallFlying());
        }

        context.runOnClient(client -> {
            AutoFlightComputer autoflight = ComputerHost.INSTANCE.getAutoflight();
            autoflight.setFlightDirectors(true);
            autoflight.setAutoThrust(true, null);
            autoflight.setAutoPilot(true, null);
        });
        flyTo(context, "climb", 190, 270);
        flyTo(context, "descend", 160, 90);

        context.runOnClient(client -> {
            AutoFlightComputer autoflight = ComputerHost.INSTANCE.getAutoflight();
            autoflight.setAutoPilot(false, false);
            autoflight.setAutoThrust(false, false);
            autoflight.setFlightDirectors(false);
        });
    }

    private static void flyTo(ClientGameTestContext context, String name, int altitude, int heading) {
        int rocketsBefore = context.computeOnClient(client -> client.player.getMainHandItem().getCount());
        context.runOnClient(client -> {
            AutoFlightComputer autoflight = ComputerHost.INSTANCE.getAutoflight();
            autoflight.setSelectedThrustMode(new SpeedThrustMode(25, null));
            autoflight.setSelectedVerticalMode(new SelectedAltitudeVerticalMode(altitude, null));
            autoflight.setSelectedLateralMode(new HeadingLateralMode(heading, null));
        });
        for (int i = 0; i < 20; i++) {
            context.runOnClient(client -> LOGGER.info("Autopilot {}: altitude {} of {}, heading {} of {}, speed {}, rockets {}", name,
                    client.player.getY(), altitude, ComputerHost.INSTANCE.getData().getHeading(), heading,
                    ComputerHost.INSTANCE.getData().getForwardVelocityPerSecond().length(), client.player.getMainHandItem().getCount()));
            context.waitTicks(20);
            if (i == 2) context.takeScreenshot("fa-autopilot-" + name);
        }

        context.runOnClient(client -> {
            AutoFlightComputer autoflight = ComputerHost.INSTANCE.getAutoflight();
            check(autoflight.getAutopilot() && autoflight.getAutoThrust() && autoflight.getFlightDirectors(), "the automation switched itself off");
            check(Math.abs(client.player.getY() - altitude) <= 10.0, "the autopilot did not reach altitude " + altitude + " but " + client.player.getY());
            float actual = ComputerHost.INSTANCE.getData().getHeading();
            check(Math.abs(actual - heading) <= 5.0f, "the autopilot did not reach heading " + heading + " but " + actual);
            check(client.player.getMainHandItem().getCount() < rocketsBefore, "auto thrust did not use any firework rockets");
        });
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
