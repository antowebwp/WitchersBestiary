package com.witchersbestiary.client.vfx;

import com.witchersbestiary.signs.SignPackets;
import com.witchersbestiary.signs.SignType;
import com.witchersbestiary.alchemy.BombVfx;
import com.witchersbestiary.equipment.armory.BloodLegacyPulse;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.render.RenderLayer;
import java.util.LinkedHashMap;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.hit.HitResult;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

public final class VfxManager {
    private static final int MAX_EFFECTS = 12;
    private static final double MAX_DISTANCE_SQUARED = 48 * 48;
    private static final LinkedHashMap<Key, Instance> ACTIVE = new LinkedHashMap<>();

    private static final int MAX_BOMBS = 24;
    private static final boolean LOW_DETAIL = Boolean.getBoolean("witchersbestiary.fxLowDetail");
    private static final GrapeshotVolume GRAPESHOT = new GrapeshotVolume();
    private static final LinkedHashMap<BombKey, BombInstance> BOMBS = new LinkedHashMap<>();

    private record BombKey(BombVfx.Kind type, int entity, long burst) {}
    private record BombInstance(BombVfx.Cue cue, long start, long end) {}
    private static final int MAX_RITUALS = 40;
    private record RitualKey(SignType sign, int entity, Vec3d center, int reaction) {
        boolean ward() { return sign == SignType.YRDEN && reaction == 0; }
    }
    private record SealCache(YrdenSeal geometry, float radius, double refreshAt) {}
    private static final LinkedHashMap<RitualKey, SealCache> SEALS = new LinkedHashMap<>();
    private static final int WARD_FADE = 14;
    private static final int SHELL_FADE = 8;
    private record Ritual(SignPackets.Visual packet, long start, long end) {}
    private static final LinkedHashMap<RitualKey, Ritual> RITUALS = new LinkedHashMap<>();

    private static long nextBurst;
    private static Instance preview;

    private record Key(int owner, boolean channelled, boolean aard, boolean storm) {}
    private record Transform(Vec3d origin, Vec3d direction, Box bounds) {}
    private record Timeline(long start, long end) {
        double opacity(double now) {
            return Math.clamp((end - now) / 2, 0, 1);
        }
    }

    private interface Emitter {
        void render(net.minecraft.client.render.VertexConsumer vertices, org.joml.Matrix4f matrix,
                    Vec3d origin, Vec3d direction, int form, float spread, double age, double opacity);
    }

    private record Instance(Transform transform, Timeline timeline, Emitter emitter,
                            net.minecraft.client.render.RenderLayer material, int form, float spread) {}

    public static void initialize() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
                literal("wbarcanefx")
                        .requires(source -> FabricLoader.getInstance().isDevelopmentEnvironment())
                        .then(literal("preview")
                                .executes(context -> startPreview(context.getSource().getPlayer(), 2))
                                .then(literal("igni")
                                        .executes(context -> startPreview(context.getSource().getPlayer(), 0))))
                        .then(literal("stop").executes(context -> {
                            preview = null;
                            return 1;
                        }))));
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((client, world) -> clear());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        ClientTickEvents.END_WORLD_TICK.register(world -> {
            long now = world.getTime();
            CascadeBursts.prune(world);
            var player = MinecraftClient.getInstance().player;
            if (player != null) for (var instance : BOMBS.values()) {
                var cue = instance.cue;
                double distance = player.squaredDistanceTo(cue.center());
                if (cue.type() == BombVfx.Kind.GRAPESHOT && distance <= MAX_DISTANCE_SQUARED)
                    CascadeBursts.tick(world, cue, now - instance.start, LOW_DETAIL || distance > 22*22);
            }
            RITUALS.entrySet().removeIf(entry -> {
                var key = entry.getKey();
                var effect = entry.getValue();
                if (effect.end <= now) return true;
                var entity = world.getEntityById(key.entity);
                return entity != null ? !entity.isAlive() && key.reaction == 0
                        : key.center == null && now - effect.start > 3;
            });
            SEALS.keySet().retainAll(RITUALS.keySet());
            ACTIVE.entrySet().removeIf(entry -> {
                var caster = world.getEntityById(entry.getKey().owner);
                return entry.getValue().timeline.end <= now || caster != null && !caster.isAlive();
            });
            BOMBS.values().removeIf(fx -> fx.end <= now || fx.cue.entityId() >= 0
                    && now - fx.start > 4 && world.getEntityById(fx.cue.entityId()) == null);
            if (preview != null && preview.timeline.end <= now) preview = null;
        });
        ClientPlayNetworking.registerGlobalReceiver(BombVfx.Cue.ID, (cue, context) -> {
            var world = context.client().world;
            if (world != null) acceptBomb(cue, world.getTime());
        });
        ClientPlayNetworking.registerGlobalReceiver(BloodLegacyPulse.Cue.ID,
                (cue, context) -> BloodLegacyFx.accept(context.client().world, cue));
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (context.matrixStack() == null || context.consumers() == null) return;
            double time = context.world().getTime() + context.tickCounter().getTickDelta(false);
            CascadeBursts.setFrustum(context.frustum());
            for (var entry : ACTIVE.entrySet()) render(context, entry.getValue(), time, entry.getKey());
            if (preview != null) render(context, preview, time, null);
            for (var entry : RITUALS.entrySet()) renderRitual(context, entry.getKey(), entry.getValue(), time);
            for (var fx : BOMBS.values()) renderBomb(context, fx, time);
            BloodLegacyFx.renderWaves(context, time);
        });
    }

    private static void clear() {
        ACTIVE.clear();
        RITUALS.clear();
        SEALS.clear();
        BOMBS.clear();
        CascadeBursts.clear();
        BloodLegacyFx.clear();
        preview = null;
    }

    private static void acceptBomb(BombVfx.Cue cue, long now) {
        int duration = switch (cue.type()) {
            case GRAPESHOT -> 26;
            case MOON_DUST -> 48;
            case SAMUM -> 24;
            case GAS -> 160;
            case IGNITION -> 34;
            case SUPPRESSION -> 120;
            case FIRE -> 100;
            case POISON -> 120;
            case FROST -> 24;
            case FROZEN -> 45;
            case ANTIMAGIC -> 80;
            case MAGIC_LOCK -> 60;
        };
        if (cue.ticks() > 0) duration = Math.min(duration, cue.ticks());
        var key = new BombKey(cue.type(), cue.entityId(), cue.entityId() < 0 ? nextBurst++ : 0);
        if (!BOMBS.containsKey(key) && BOMBS.size() >= MAX_BOMBS) BOMBS.pollFirstEntry();
        BOMBS.put(key, new BombInstance(cue, now, now + duration));
    }

    private static void renderBomb(WorldRenderContext context, BombInstance fx, double time) {
        var cue = fx.cue;
        var center = cue.center();
        if (cue.entityId() >= 0) {
            var entity = context.world().getEntityById(cue.entityId());
            if (entity == null || entity.isRemoved()) return;
            center = entity.getPos();
            if (cue.type() == BombVfx.Kind.SUPPRESSION || cue.type() == BombVfx.Kind.MAGIC_LOCK)
                center = center.add(0, entity.getHeight() + .24, 0);
        }
        var camera = context.camera().getPos();
        double distance = camera.squaredDistanceTo(center);
        if (distance > MAX_DISTANCE_SQUARED || fx.end <= time) return;
        if (context.frustum() != null && !context.frustum().isVisible(new Box(center, center).expand(5))) return;
        double age = time - fx.start;
        if (cue.type() == BombVfx.Kind.GRAPESHOT) {
            GRAPESHOT.render(context, center.add(0,.45,0), age);
        }
        var mesh = new PixelMesh(context.consumers().getBuffer(RenderLayer.getDebugQuads()),
                context.matrixStack().peek().getPositionMatrix());
        boolean coarse = LOW_DETAIL || distance > 22*22;
        var relative = center.subtract(camera);
        BombVolumes.render(mesh, cue, relative, age, fx.end - time, coarse);
        BombMist.render(context, cue, relative, age, fx.end - time, coarse);
    }

    public static void ritual(SignPackets.Visual packet, long now) {
        var sign = SignType.byIndex(packet.sign());
        boolean ward = sign == SignType.YRDEN && (packet.form() < 4 || packet.form() == 9);
        boolean reaction = sign == SignType.QUEN || sign == SignType.YRDEN && !ward
                || sign == SignType.AXII && packet.form() == SignPackets.AXII_MISS;
        var center = reaction || ward ? packet.from() : null;
        var key = new RitualKey(sign, packet.owner(), center, reaction ? packet.form() : 0);
        var previous = RITUALS.get(key);
        long start = previous != null && previous.end > now && ward ? previous.start : now;
        if (sign == SignType.QUEN && packet.form() == SignPackets.QUEN_SHATTER)
            RITUALS.remove(new RitualKey(SignType.QUEN, packet.owner(), null, 0));
        boolean aftermath = sign == SignType.QUEN && (packet.form() == 5 || packet.form() == SignPackets.QUEN_SHATTER);
        int tail = ward ? WARD_FADE : aftermath ? 5 : 0;
        putRitual(key, new Ritual(packet, start, now + packet.ticks() + tail));
    }

    public static void quen(SignPackets.QuenShell packet, long now) {
        var key = new RitualKey(SignType.QUEN, packet.entityId(), null, 0);
        var previous = RITUALS.get(key);
        if (packet.ticks() == 0) {
            if (previous != null) putRitual(key, new Ritual(previous.packet, previous.start,
                    Math.min(previous.end, now + SHELL_FADE)));
            return;
        }
        long start = previous != null && previous.end > now ? previous.start : now;
        putRitual(key, new Ritual(new SignPackets.Visual(packet.entityId(), SignType.QUEN.ordinal(), packet.form(),
                packet.ticks(), Vec3d.ZERO, Vec3d.ZERO, packet.integrity()), start,
                now + packet.ticks() + SHELL_FADE));
    }

    public static void ice(int entity, int ticks, long now) {
        putRitual(new RitualKey(null, entity, null, 0), new Ritual(null, now, now + Math.clamp(ticks, 1, 60)));
    }

    private static void putRitual(RitualKey key, Ritual ritual) {
        if (!RITUALS.containsKey(key) && RITUALS.size() >= MAX_RITUALS) RITUALS.pollFirstEntry();
        RITUALS.put(key, ritual);
    }

    private static void renderRitual(WorldRenderContext context, RitualKey key, Ritual effect, double time) {
        var entity = key.center == null ? context.world().getEntityById(key.entity) : null;
        if (key.center == null && (entity == null || !entity.isAlive())) return;
        var point = entity == null ? key.center : entity.getLerpedPos(context.tickCounter().getTickDelta(false));
        var camera = context.camera().getPos();
        double distance = camera.squaredDistanceTo(point);
        if (time >= effect.end || distance > MAX_DISTANCE_SQUARED) return;
        var packet = effect.packet;
        double radius = packet == null ? 2 : Math.max(1.5, packet.radius());
        if (context.frustum() != null && !context.frustum().isVisible(new Box(point, point).expand(radius + 1))) return;
        var matrix = context.matrixStack().peek().getPositionMatrix();
        var buffers = context.consumers();
        var mesh = new PixelMesh(buffers.getBuffer(RenderLayer.getDebugQuads()), matrix);
        var origin = point.subtract(camera);
        double age = Math.max(0, time - effect.start);
        int falloff = key.ward() ? WARD_FADE : key.sign == null ? 9
                : key.sign == SignType.QUEN && (key.reaction == 0 || key.reaction == 5 || key.reaction == SignPackets.QUEN_SHATTER)
                ? SHELL_FADE : 4;
        double fade = PixelMesh.unit((effect.end - time) / falloff);
        if (key.ward() && Float.isFinite(packet.intensity())) fade *= Math.clamp(packet.intensity(), .55, 1.18);
        if (key.sign == null) {
            SignRituals.ice(mesh, origin.add(0, .04, 0), Math.min(1.6, .35 + entity.getWidth() * .55), age, fade);
        } else if (key.ward()) {
            var cached = SEALS.get(key);
            if (cached == null || cached.radius != packet.radius() || time >= cached.refreshAt) {
                cached = new SealCache(new YrdenSeal(context.world(), point, packet.radius()), packet.radius(), time + 20);
                SEALS.put(key, cached);
            }
            cached.geometry.draw(new SignSurface(buffers.getBuffer(YrdenSeal.LAYER), matrix),
                    camera, point, packet.owner(), packet.form(), age, fade, false);
            cached.geometry.draw(new SignSurface(buffers.getBuffer(YrdenSeal.GLOW), matrix),
                    camera, point, packet.owner(), packet.form(), age, fade, true);
            cached.geometry.atmosphere(new ArcaneSprites(new SignSurface(buffers.getBuffer(ArcaneSprites.LAYER), matrix)),
                    camera, point, packet.form(), age, fade);
            cached.geometry.sparks(new PixelMesh(buffers.getBuffer(RenderLayer.getDebugQuads()), matrix), camera, age, fade*.72);
        } else if (key.sign == SignType.YRDEN) {
            boolean materialize = packet.form() == SignPackets.YRDEN_MATERIALIZE;
            SignRituals.spectral(mesh, origin, materialize, packet.radius(), age, fade*.58);
            ArcaneAtmosphere.spectral(new ArcaneSprites(new SignSurface(buffers.getBuffer(ArcaneSprites.LAYER), matrix)),
                    origin, materialize, packet.radius(), age, fade);
        } else if (key.sign == SignType.QUEN) {
            if (key.reaction != 0) {
                var focus = context.camera().getFocusedEntity();
                boolean local = focus != null && packet.owner() == focus.getId() && !context.camera().isThirdPerson();
                var direction = packet.to().subtract(packet.from());
                QuenVeil.reaction(mesh, origin, direction, packet.form(), packet.radius(), age, fade*.59, local);
                ArcaneAtmosphere.shieldReaction(new ArcaneSprites(new SignSurface(buffers.getBuffer(ArcaneSprites.LAYER), matrix)),
                        origin, direction, packet.form(), packet.radius(), age, local ? fade*.64 : fade, local);
            } else {
                var center = origin.add(0, entity.getHeight() * .53, 0);
                boolean local = context.camera().getFocusedEntity() == entity && !context.camera().isThirdPerson();
                QuenVeil.shell(new SignSurface(buffers.getBuffer(QuenVeil.LAYER), matrix), center,
                        packet.form(), entity.getWidth(), entity.getHeight(), packet.radius(), age, fade, local);
                QuenVeil.details(new PixelMesh(buffers.getBuffer(RenderLayer.getDebugQuads()), matrix), center,
                        packet.form(), entity.getHeight(), entity.getWidth(), packet.radius(), age, fade, local);
                ArcaneAtmosphere.shield(new ArcaneSprites(new SignSurface(buffers.getBuffer(ArcaneSprites.LAYER), matrix)),
                        center, packet.form(), entity.getWidth(), entity.getHeight(), packet.radius(), age, fade, local);
            }
        } else if (key.sign == SignType.AXII) {
            boolean miss = packet.form() == SignPackets.AXII_MISS;
            var head = miss ? packet.to().subtract(camera) : origin.add(0, entity.getStandingEyeHeight() + .42, 0);
            var caster = packet.from().subtract(camera);
            SignRituals.mind(mesh, head, caster, packet.form(), age, fade*.77, miss);
            ArcaneAtmosphere.mind(new ArcaneSprites(new SignSurface(buffers.getBuffer(ArcaneSprites.LAYER), matrix)),
                    head, caster, packet.form(), age, fade, miss);
        }
    }

    public static void aard(SignPackets.Visual packet, long now) {
        var key = new Key(packet.owner(), false, true, false);
        if (!ACTIVE.containsKey(key) && ACTIVE.size() >= MAX_EFFECTS) ACTIVE.pollFirstEntry();
        var delta = packet.to().subtract(packet.from());
        var origin = packet.from();
        var bounds = new Box(origin, origin).expand(delta.length() + 1);
        ACTIVE.put(key, new Instance(new Transform(origin, delta, bounds),
                new Timeline(now, now + packet.ticks()),
                (out, matrix, center, direction, form, spread, age, opacity) ->
                        {
                            var mesh = new PixelMesh(out, matrix);
                            if (form == 0) SignVolumes.aard(mesh, center, direction, form, spread, age, opacity);
                            else SignRituals.air(mesh, center, direction, form, age, opacity);
                        },
                RenderLayer.getDebugQuads(), packet.form(), packet.radius()));
    }

    public record Counts(int signs, int bombs, int cascadeEmitters, int cascadeParticles) {}

    public static Counts counts() {
        return new Counts(ACTIVE.size() + RITUALS.size(), BOMBS.size(), CascadeBursts.emitters(), CascadeBursts.particles());
    }

    private static Transform localBreath(WorldRenderContext context, Transform packet, Key key) {
        var player = MinecraftClient.getInstance().player;
        if (key == null || !key.channelled || player == null || key.owner != player.getId()) return packet;
        float delta = context.tickCounter().getTickDelta(false);
        var eye = player.getCameraPosVec(delta).add(0, -.12, 0);
        var aim = player.getRotationVec(delta);
        double reach = packet.direction.length();
        var requested = eye.add(aim.multiply(reach + .35));
        var hit = context.world().raycast(new RaycastContext(eye, requested, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, player));
        double distance = eye.distanceTo(hit.getPos());
        if (hit.getType() != HitResult.Type.MISS) {
            double normal = Math.abs(aim.dotProduct(Vec3d.of(hit.getSide().getVector())));
            distance = Math.max(0, distance - Math.min(.38, .28 * Math.sqrt(Math.max(0, 1 - normal*normal)) / Math.max(.05, normal)));
        }
        var from = eye.add(aim.multiply(Math.min(.35, distance)));
        var to = eye.add(aim.multiply(distance));
        return new Transform(from, to.subtract(from), new Box(from, to).expand(1));
    }

    private static void render(WorldRenderContext context, Instance instance, double time, Key key) {
        var transform = localBreath(context, instance.transform, key);
        var camera = context.camera().getPos();
        double opacity = instance.timeline.opacity(time);
        if (opacity <= 0 || camera.squaredDistanceTo(transform.origin) > MAX_DISTANCE_SQUARED) return;
        if (context.frustum() != null && !context.frustum().isVisible(transform.bounds)) return;
        instance.emitter.render(context.consumers().getBuffer(instance.material),
                context.matrixStack().peek().getPositionMatrix(), transform.origin.subtract(camera),
                transform.direction, instance.form, instance.spread, time - instance.timeline.start, opacity);
    }

    private static int startPreview(ClientPlayerEntity player, int form) {
        var forward = player.getRotationVec(1);
        var from = player.getEyePos().add(forward.multiply(1.2)).add(0, -.4, 0);
        var to = from.add(forward.multiply(5));
        long now = player.getWorld().getTime();
        preview = fire(from, to, now, now + (form == 2 ? 200 : 9), form, form == 2 ? .45f : 27f);
        return 1;
    }

    public static void igni(SignPackets.Visual packet, long now) {
        var key = new Key(packet.owner(), packet.form() == 2, false, packet.form() == 4);
        var previous = ACTIVE.get(key);
        if (previous == null && ACTIVE.size() >= MAX_EFFECTS) ACTIVE.pollFirstEntry();
        long start = key.channelled && previous != null && previous.timeline.end > now
                ? previous.timeline.start : now;
        ACTIVE.put(key, fire(packet.from(), packet.to(), start, now + packet.ticks(), packet.form(), packet.radius()));
        var client = MinecraftClient.getInstance();
        if (packet.form() == 1 && client.player != null && client.world != null) {
            double distance = client.player.squaredDistanceTo(packet.from());
            if (distance <= MAX_DISTANCE_SQUARED)
                CascadeBursts.fireburst(client.world, packet.from().add(0, -.32, 0),
                        now ^ packet.owner(), LOW_DETAIL || distance > 22 * 22);
        }
    }

    private static Instance fire(Vec3d from, Vec3d to, long start, long end, int form, float spread) {
        var direction = to.subtract(from);
        if (form == 4) {
            var bounds = new Box(from, from).expand(spread + 1, 4, spread + 1);
            return new Instance(new Transform(from, direction, bounds), new Timeline(start, end),
                (out, matrix, center, delta, shape, radius, age, fade) ->
                    SignRituals.firestorm(new PixelMesh(out, matrix), center, radius, age, fade, LOW_DETAIL),
                RenderLayer.getDebugQuads(), form, spread);
        }
        double padding = form == 2 ? 1 : direction.length() + 1;
        var transform = new Transform(from, direction, new Box(from, to).expand(padding));
        if (form == 1 || form == 3)
            return new Instance(transform, new Timeline(start, end), (out, matrix, center, delta, shape, ignored, age, fade) ->
                            SignRituals.flame(new PixelMesh(out, matrix), center, delta, shape, age, fade),
                    RenderLayer.getDebugQuads(), form, spread);
        return new Instance(transform, new Timeline(start, end), SignVolumes::fire, RenderLayer.getDebugQuads(), form, spread);
    }
}
