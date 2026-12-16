package com.witchersbestiary.quest;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

public final class StoryNpcEntity extends PathAwareEntity implements GeoEntity {
    static final String TYPE_ID = "witchersbestiary:story_npc";
    private static final TrackedData<String> PROFILE = DataTracker.registerData(StoryNpcEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<String> LOOK = DataTracker.registerData(StoryNpcEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<Boolean> TALKING = DataTracker.registerData(StoryNpcEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Float> SPEED = DataTracker.registerData(StoryNpcEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.story_npc.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.story_npc.walk");
    private static final RawAnimation TALK = RawAnimation.begin().thenLoop("animation.story_npc.talk");
    static final Set<String> GESTURES = Set.of("greet", "think", "surprise", "disagree");
    private final AnimatableInstanceCache animations = GeckoLibUtil.createInstanceCache(this);
    private final Set<UUID> listeners = new LinkedHashSet<>();
    private NpcAppearance appearance = NpcAppearance.DEFAULT;
    private int motionTicks;

    public StoryNpcEntity(EntityType<? extends StoryNpcEntity> type, World world) {
        super(type, world);
        setPersistent();
    }

    static void initialize() {
        net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry.register(
                StoryNpcSpawns.TYPE, createMobAttributes().add(EntityAttributes.GENERIC_MAX_HEALTH, 24)
                        .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, .23)
                        .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 12));
    }

    @Override protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(PROFILE, "");
        builder.add(LOOK, NpcAppearance.DEFAULT.packed());
        builder.add(TALKING, false);
        builder.add(SPEED, 0f);
    }

    public String profileId() { return dataTracker.get(PROFILE); }
    public NpcAppearance appearance() { return appearance; }
    public boolean talking() { return dataTracker.get(TALKING); }
    public float groundSpeed() { return dataTracker.get(SPEED); }

    void configure(String profileId, QuestText name, NpcAppearance appearance) {
        dataTracker.set(PROFILE, profileId);
        dataTracker.set(LOOK, appearance.packed());
        setCustomName(name.text());
    }

    @Override public void onTrackedDataSet(TrackedData<?> data) {
        super.onTrackedDataSet(data);
        if (LOOK.equals(data)) appearance = NpcAppearance.unpack(dataTracker.get(LOOK));
    }

    @Override protected void initGoals() {
        goalSelector.add(0, new SwimGoal(this));
        goalSelector.add(2, new Goal() {
            {
                setControls(java.util.EnumSet.of(Control.MOVE, Control.LOOK));
            }
            @Override public boolean canStart() { return talking(); }
            @Override public boolean shouldContinue() { return talking(); }
            @Override public void start() { getNavigation().stop(); }
            @Override public boolean shouldRunEveryTick() { return true; }
            @Override public void tick() {
                if (!(getWorld() instanceof ServerWorld world)) return;
                ServerPlayerEntity nearest = null;
                double distance = 36;
                for (var listener : listeners) {
                    if (!(world.getEntity(listener) instanceof ServerPlayerEntity player) || !player.isAlive()) continue;
                    double candidate = squaredDistanceTo(player);
                    if (candidate < distance) {
                        nearest = player;
                        distance = candidate;
                    }
                }
                if (nearest != null) getLookControl().lookAt(nearest, 18, 22);
            }
        });
        goalSelector.add(4, new WanderAroundFarGoal(this, .55, 60) {
            @Override public boolean canStart() { return !talking() && super.canStart(); }
        });
        goalSelector.add(5, new LookAtEntityGoal(this, PlayerEntity.class, 6));
        goalSelector.add(6, new LookAroundGoal(this));
    }

    void beginConversation(UUID player) {
        if (!listeners.add(player) || listeners.size() != 1) return;
        getNavigation().stop();
        dataTracker.set(TALKING, true);
        gesture("greet");
    }

    void endConversation(UUID player) {
        if (listeners.remove(player) && listeners.isEmpty()) dataTracker.set(TALKING, false);
    }

    void gesture(String name) {
        if (GESTURES.contains(name)) triggerAnim("story", name);
    }

    @Override public void tick() {
        double x = getX();
        double z = getZ();
        super.tick();
        if (getWorld().isClient()) return;
        double speed = Math.hypot(getX() - x, getZ() - z);
        if (!talking() && isOnGround() && speed > .012) {
            motionTicks = 3;
            dataTracker.set(SPEED, Math.round((float) speed * 200) * .005f);
        } else if (talking() || motionTicks == 0 || --motionTicks == 0) {
            dataTracker.set(SPEED, 0f);
        }
    }

    private net.minecraft.util.math.BlockPos home;

    void anchorAt(net.minecraft.util.math.BlockPos pos) {
        home = pos.toImmutable();
        setPositionTarget(home, 6);
    }

    @Override public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putString("StoryProfile", profileId());
        nbt.putString("StoryAppearance", appearance.packed());
        if (home != null) nbt.putLong("StoryHome", home.asLong());
    }

    @Override public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.contains("StoryHome")) anchorAt(net.minecraft.util.math.BlockPos.fromLong(nbt.getLong("StoryHome")));
        dataTracker.set(PROFILE, nbt.getString("StoryProfile"));
        var savedName = getCustomName();
        if (savedName != null && savedName.getContent() instanceof net.minecraft.text.PlainTextContent)
            setCustomName(QuestText.literal(savedName.getString()).text());
        if (nbt.contains("StoryAppearance")) {
            try {
                dataTracker.set(LOOK, NpcAppearance.unpack(nbt.getString("StoryAppearance")).packed());
            } catch (IllegalArgumentException e) {
                QuestServer.LOG.warn("Invalid saved appearance for {}", getUuid(), e);
            }
        }
    }

    @Override public void registerControllers(AnimatableManager.ControllerRegistrar registrar) {
        var controller = new AnimationController<>(this, "story", 4, state -> {
            var active = state.getController();
            if (active.getTriggeredAnimation() != null) {
                active.setAnimationSpeed(1);
                return PlayState.CONTINUE;
            }
            float speed = groundSpeed();
            active.setAnimationSpeed(speed == 0 || talking() ? 1 : Math.clamp(speed / .044, .45, 2.65));
            return state.setAndContinue(talking() ? TALK : speed > 0 ? WALK : IDLE);
        });
        GESTURES.forEach(name -> controller.triggerableAnim(name, RawAnimation.begin().thenPlay("animation.story_npc." + name)));
        controller.receiveTriggeredAnimations();
        registrar.add(controller);
    }

    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return animations; }
}
