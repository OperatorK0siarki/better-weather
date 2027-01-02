package dev.betterweather;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(BetterWeather.ID)
public class BetterWeather {
    public static final String ID = "betterweather";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, ID);

    public static final DeferredBlock<RainWaterBlock> RAIN_WATER = BLOCKS.register("rain_water",
            () -> new RainWaterBlock(BlockBehaviour.Properties.of().replaceable().noCollission().instabreak()
                    .noOcclusion().noLootTable().randomTicks().sound(SoundType.EMPTY).pushReaction(PushReaction.DESTROY)));
    /** Only used to draw hailstones. */
    public static final DeferredBlock<Block> WHITE_ICE = BLOCKS.register("white_ice",
            () -> new Block(BlockBehaviour.Properties.of().sound(SoundType.GLASS)));
    public static final DeferredBlock<Block> BROKEN_REDSTONE_LAMP = BLOCKS.register("broken_redstone_lamp",
            () -> new Block(BlockBehaviour.Properties.of().strength(0.3f).sound(SoundType.GLASS)));
    public static final DeferredBlock<Block> BROKEN_SEA_LANTERN = BLOCKS.register("broken_sea_lantern",
            () -> new Block(BlockBehaviour.Properties.of().strength(0.3f).sound(SoundType.GLASS)));
    public static final DeferredBlock<Block> BROKEN_LANTERN = BLOCKS.register("broken_lantern",
            () -> new net.minecraft.world.level.block.LanternBlock(BlockBehaviour.Properties.of().strength(0.5f)
                    .sound(SoundType.LANTERN).noOcclusion().pushReaction(PushReaction.DESTROY)));
    public static final DeferredBlock<Block> BROKEN_SOUL_LANTERN = BLOCKS.register("broken_soul_lantern",
            () -> new net.minecraft.world.level.block.LanternBlock(BlockBehaviour.Properties.of().strength(0.5f)
                    .sound(SoundType.LANTERN).noOcclusion().pushReaction(PushReaction.DESTROY)));
    public static final DeferredHolder<EntityType<?>, EntityType<HailStone>> HAIL = ENTITIES.register("hail_stone",
            () -> EntityType.Builder.<HailStone>of(HailStone::new, MobCategory.MISC)
                    .sized(0.3f, 0.3f).noSave().clientTrackingRange(6).updateInterval(3).build("hail_stone"));
    public static final DeferredHolder<SoundEvent, SoundEvent> HEAVY_RAIN = SOUNDS.register("heavy_rain",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, "heavy_rain")));

    public static final DeferredHolder<EntityType<?>, EntityType<FallenTree>> FALLEN_TREE = ENTITIES.register("fallen_tree",
            () -> EntityType.Builder.<FallenTree>of(FallenTree::new, MobCategory.MISC)
                    .sized(0.9f, 0.9f).clientTrackingRange(8).updateInterval(20).build("fallen_tree"));
    public static final DeferredHolder<EntityType<?>, EntityType<FlyingLeaves>> LEAF_CLUMP = ENTITIES.register("leaf_clump",
            () -> EntityType.Builder.<FlyingLeaves>of(FlyingLeaves::new, MobCategory.MISC)
                    .sized(0.6f, 0.6f).noSave().clientTrackingRange(6).updateInterval(3).build("leaf_clump"));
    public static final DeferredHolder<SoundEvent, SoundEvent> BRANCH = SOUNDS.register("branch_hit",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, "branch_hit")));
    public static final DeferredHolder<SoundEvent, SoundEvent> RUSTLE = SOUNDS.register("rustle",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, "rustle")));
    public static final DeferredHolder<SoundEvent, SoundEvent> CREAK = SOUNDS.register("creak",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, "creak")));
    public static final DeferredHolder<SoundEvent, SoundEvent> SNAP = SOUNDS.register("snap",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, "snap")));
    public static final DeferredHolder<SoundEvent, SoundEvent> ROAR = SOUNDS.register("roar",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, "roar")));
    public static final DeferredHolder<SoundEvent, SoundEvent> WIND = SOUNDS.register("wind",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, "wind")));

    public static void syncWind(MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(WindPayload.of(WeatherData.get(server).wind));
    }

    public BetterWeather(IEventBus modBus) {
        if (net.neoforged.fml.ModList.get().isLoaded("sable")) WindSable.register();
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(
                WindPayload.TYPE, WindPayload.CODEC,
                (payload, context) -> Wind.client = payload.wind()));
        BLOCKS.register(modBus);
        ENTITIES.register(modBus);
        SOUNDS.register(modBus);

        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(
                WeatherPayload.TYPE, WeatherPayload.CODEC,
                (payload, context) -> dev.betterweather.client.ClientWeather.accept(payload)));

        NeoForge.EVENT_BUS.addListener(this::commands);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> WindCommand.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent event) -> Wind.server = Wind.CALM);

        // Vanilla /weather clear, rain and thunder take over from this mod's weather.
        NeoForge.EVENT_BUS.addListener((CommandEvent event) -> {
            String text = event.getParseResults().getReader().getString();
            if (text.startsWith("/")) text = text.substring(1);
            if (text.startsWith("weather clear") || text.startsWith("weather rain") || text.startsWith("weather thunder")) {
                MinecraftServer server = event.getParseResults().getContext().getSource().getServer();
                WeatherData data = WeatherData.get(server);
                data.set(Kind.NORMAL);
                sync(server);
            }
        });

        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
                WeatherTicker.tick(level);
                WindTicker.tick(level);
            }
        });

        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                WeatherData data = WeatherData.get(player.getServer());
                data.raining = player.getServer().overworld().getLevelData().isRaining();
                PacketDistributor.sendToPlayer(player, data.payload());
                PacketDistributor.sendToPlayer(player, WindPayload.of(data.wind));
            }
        });
    }

    public static void sync(MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(WeatherData.get(server).payload());
    }

    private void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("weather").requires(s -> s.hasPermission(2))
                .then(Commands.literal("lightrain")
                        .executes(c -> start(c, Kind.LIGHT, 600))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(10, 100000))
                                .executes(c -> start(c, Kind.LIGHT, IntegerArgumentType.getInteger(c, "seconds")))))
                .then(Commands.literal("heavyrain")
                        .executes(c -> start(c, Kind.HEAVY, 600))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(10, 100000))
                                .executes(c -> start(c, Kind.HEAVY, IntegerArgumentType.getInteger(c, "seconds")))))
                .then(Commands.literal("hail")
                        .then(Commands.argument("size", IntegerArgumentType.integer(1, 10))
                                .executes(c -> hail(c, 300))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(10, 100000))
                                        .executes(c -> hail(c, IntegerArgumentType.getInteger(c, "seconds")))))));
    }

    private int hail(CommandContext<CommandSourceStack> c, int seconds) {
        WeatherData.get(c.getSource().getServer()).hailSize = IntegerArgumentType.getInteger(c, "size");
        return start(c, Kind.HAIL, seconds);
    }

    private int start(CommandContext<CommandSourceStack> c, Kind kind, int seconds) {
        MinecraftServer server = c.getSource().getServer();
        server.overworld().setWeatherParameters(0, seconds * 20, true, false);
        WeatherData.get(server).set(kind);
        WeatherData.get(server).raining = true;
        sync(server);
        c.getSource().sendSuccess(() -> Component.literal("Weather: " + kind.label + " for " + seconds + " s"), true);
        return 1;
    }
}
