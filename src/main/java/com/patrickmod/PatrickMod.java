package com.patrickmod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(PatrickMod.MOD_ID)
public class PatrickMod {
    public static final String MOD_ID = "patrick";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    static final int FRAMES = 181;
    static final int TICKS_PER_FRAME = 2;
    static final int DURATION_TICKS = 362;
    static final float PATRICK_SIZE = 1.4F;
    static final float KID_SIZE = 1.9F;
    static final int RED_FLASH_TICKS = 8;
    static final int RED = 16733525;
    static final int WHITE = 16777215;

    private static final String FREEZE_MODIFIER_UUID = "d3b07384-d9a0-4f5c-a3ad-9b0000000001";
    private static final int PATRICK_CMD_BASE = 1000;
    private static final int KID_CMD_BASE = 2000;

    private static int session;
    private static int nextId;
    private static int ticks;
    private static final List<Effect> ACTIVE = new ArrayList<>();
    private static final Set<String> FROZEN_RABBITS = new HashSet<>();
    private static final Set<String> KID_PLAYERS = new HashSet<>();

    public PatrickMod() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        session = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        ACTIVE.clear();
        FROZEN_RABBITS.clear();
        KID_PLAYERS.clear();
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        MinecraftServer server = event.getServer();
        for (Effect e : new ArrayList<>(ACTIVE)) {
            finish(server, e);
        }
        ACTIVE.clear();
    }

    @SubscribeEvent
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget().getType() == EntityType.RABBIT && !event.getEntity().isSpectator()) {
            if (event.getItemStack().isEmpty()) {
                return;
            }
            if (event.getLevel().isClientSide()) {
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                MinecraftServer server = serverLevel.getServer();
                String rabbit = event.getTarget().getStringUUID();
                String who = event.getEntity().getStringUUID();

                run(server, "execute at " + rabbit + " run particle minecraft:smoke ~ ~0.45 ~ 0.2 0.2 0.2 0.02 10");
                if (!FROZEN_RABBITS.contains(rabbit)) {
                    start(server, rabbit, KID_PLAYERS.contains(who) ? null : who);
                }

                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onLivingDamage(LivingDamageEvent event) {
        LivingEntity entity = event.getEntity();
        Effect e = find(entity.getStringUUID());
        if (e != null && event.getAmount() > 0.0F && entity.level() instanceof ServerLevel serverLevel) {
            if (e.redTicks <= 0) {
                setTint(serverLevel.getServer(), e.patrickTag(), RED);
            }
            e.redTicks = RED_FLASH_TICKS;
        }
    }

    @SubscribeEvent
    public void onLivingDeath(LivingDeathEvent event) {
        LivingEntity entity = event.getEntity();
        Effect e = find(entity.getStringUUID());
        if (e != null && entity.level() instanceof ServerLevel serverLevel) {
            MinecraftServer server = serverLevel.getServer();
            run(server, "execute at " + e.rabbit + " run particle minecraft:poof ~ ~0.7 ~ 0.4 0.5 0.4 0.03 25");
            run(server, "stopsound @a neutral patrick:patrick.meme");
            finish(server, e);
            ACTIVE.remove(e);
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side.isClient() || event.getServer() == null) {
            return;
        }
        MinecraftServer server = event.getServer();

        for (Effect e : new ArrayList<>(ACTIVE)) {
            ++e.age;
            if (e.age >= DURATION_TICKS) {
                finish(server, e);
                ACTIVE.remove(e);
            } else {
                if (e.age % TICKS_PER_FRAME == 0) {
                    int frameIndex = Math.min(e.age / TICKS_PER_FRAME, FRAMES - 1);
                    setModel(server, e.patrickTag(), PATRICK_CMD_BASE + frameIndex);
                    if (e.player != null) {
                        setModel(server, e.kidTag(), KID_CMD_BASE + frameIndex);
                    }
                }

                if (e.redTicks > 0 && --e.redTicks == 0) {
                    setTint(server, e.patrickTag(), WHITE);
                }

                // Не даём зайцу прыгать: обнуляем вертикальную скорость вверх, если он пытается подпрыгнуть
                run(server, "execute as " + e.rabbit + " run data merge entity @s {OnGround:1b}");
                run(server, "execute as @e[type=minecraft:item_display,tag=" + e.patrickTag() + "] at " + e.rabbit + " run tp @s ~ ~ ~");
                if (e.player != null) {
                    run(server, "execute as @e[type=minecraft:item_display,tag=" + e.kidTag() + "] at " + e.player + " run tp @s ~ ~ ~");
                }
            }
        }

        if (++ticks % 40 == 0) {
            String old = "tag=patrick_frozen,tag=!patrick_s" + session;
            run(server, "effect clear @e[type=minecraft:rabbit," + old + "] minecraft:invisibility");
            run(server, "execute as @e[type=minecraft:rabbit," + old + "] run data merge entity @s {NoAI:0b,Invulnerable:0b,Silent:0b}");
            run(server, "execute as @e[type=minecraft:rabbit," + old + "] run attribute @s minecraft:generic.movement_speed modifier remove " + FREEZE_MODIFIER_UUID);
            run(server, "tag @e[type=minecraft:rabbit," + old + "] remove patrick_frozen");
            run(server, "kill @e[type=minecraft:item_display,tag=patrick,tag=!patrick_s" + session + "]");
        }
    }

    private static void start(MinecraftServer server, String rabbit, String player) {
        Effect e = new Effect(nextId++, rabbit, player);
        String s = "patrick_s" + session;

        // Убрали jump_boost 128 (из-за него заяц проваливался сквозь пол в 1.20.1)
        run(server, "data merge entity " + rabbit + " {Silent:1b}");
        run(server, "attribute " + rabbit + " minecraft:generic.movement_speed modifier add " + FREEZE_MODIFIER_UUID + " freeze -1.0 multiply_total");
        run(server, "effect give " + rabbit + " minecraft:invisibility 25 0 true");
        run(server, "tag " + rabbit + " add patrick_frozen");
        run(server, "tag " + rabbit + " add " + s);

        run(server, "execute at " + rabbit + " run summon minecraft:item_display ~ ~ ~ "
                + display(new String[]{"patrick", s, e.patrickTag()}, PATRICK_CMD_BASE, PATRICK_SIZE, 0.45F));

        if (player != null) {
            run(server, "effect give " + player + " minecraft:invisibility 20 0 true");
            run(server, "execute at " + player + " run summon minecraft:item_display ~ ~ ~ "
                    + display(new String[]{"patrick", s, e.kidTag()}, KID_CMD_BASE, KID_SIZE, 0.5F));
            KID_PLAYERS.add(player);
        }

        run(server, "execute at " + rabbit + " run playsound patrick:patrick.meme neutral @a ~ ~ ~ 1 1");
        FROZEN_RABBITS.add(rabbit);
        ACTIVE.add(e);
    }

    private static void finish(MinecraftServer server, Effect e) {
        run(server, "kill @e[type=minecraft:item_display,tag=" + e.patrickTag() + "]");
        run(server, "kill @e[type=minecraft:item_display,tag=" + e.kidTag() + "]");
        run(server, "effect clear " + e.rabbit + " minecraft:invisibility");
        run(server, "data merge entity " + e.rabbit + " {Silent:0b}");
        unfreeze(server, e.rabbit);
        run(server, "tag " + e.rabbit + " remove patrick_frozen");
        run(server, "tag " + e.rabbit + " remove patrick_s" + session);
        FROZEN_RABBITS.remove(e.rabbit);

        if (e.player != null) {
            run(server, "effect clear " + e.player + " minecraft:invisibility");
            KID_PLAYERS.remove(e.player);
        }
    }

    private static void unfreeze(MinecraftServer server, String rabbit) {
        run(server, "attribute " + rabbit + " minecraft:generic.movement_speed modifier remove " + FREEZE_MODIFIER_UUID);
    }

    private static Effect find(String rabbit) {
        for (Effect e : ACTIVE) {
            if (e.rabbit.equals(rabbit)) {
                return e;
            }
        }
        return null;
    }

    private static void setTint(MinecraftServer server, String tag, int rgb) {
        run(server, "data modify entity @e[type=minecraft:item_display,tag=" + tag + ",limit=1] item.tag.display.color set value " + rgb);
    }

    private static void setModel(MinecraftServer server, String tag, int customModelData) {
        run(server, "data modify entity @e[type=minecraft:item_display,tag=" + tag + ",limit=1] item.tag.CustomModelData set value " + customModelData);
    }

    private static String display(String[] tags, int customModelData, float size, float shadow) {
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < tags.length; ++i) {
            if (i > 0) {
                t.append(',');
            }
            t.append('"').append(tags[i]).append('"');
        }

        return String.format(
                Locale.ROOT,
                "{Tags:[%s],billboard:\"vertical\",view_range:64.0f,teleport_duration:1,shadow_radius:%.2ff,shadow_strength:0.9f,item:{id:\"minecraft:leather_horse_armor\",Count:1b,tag:{CustomModelData:%d,display:{color:%d}}},transformation:{translation:[0f,%.3ff,0f],left_rotation:[0f,1f,0f,0f],scale:[%.3ff,%.3ff,0.05f],right_rotation:[0f,0f,0f,1f]}}",
                t, shadow, customModelData, WHITE, size / 2.0F, size, size
        );
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withSuppressedOutput(),
                command
        );
    }

    private static final class Effect {
        final int id;
        final String rabbit;
        final String player;
        int age;
        int redTicks;

        Effect(int id, String rabbit, String player) {
            this.id = id;
            this.rabbit = rabbit;
            this.player = player;
        }

        String patrickTag() {
            return "patrick_e" + this.id + "_r";
        }

        String kidTag() {
            return "patrick_e" + this.id + "_k";
        }
    }
}