package com.witchersbestiary.client.quest;

import com.witchersbestiary.quest.StoryNpcEntity;
import com.witchersbestiary.quest.NpcAppearance;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class StoryNpcModel extends GeoModel<StoryNpcEntity> {
    private static final Identifier MOTION = Identifier.of("witchersbestiary:animations/story_npc.animation.json");
    private static final Map<String, Identifier> GEOMETRIES = resources("geo/", ".geo.json");
    private static final Map<String, Identifier> TEXTURES = resources("textures/entity/", ".png");
    private final Map<String, Rig> rigs = new HashMap<>();

    private record Lid(GeoBone bone, float delay) {}

    private static final class Rig {
        private final GeoBone root;
        private final Map<String, List<GeoBone>> modules = new HashMap<>();
        private final Map<String, List<Lid>> lids = new HashMap<>();
        private final List<GeoBone> visible = new ArrayList<>();
        private NpcAppearance displayed;

        Rig(GeoBone root, Iterable<GeoBone> bones) {
            this.root = root;
            for (var bone : bones) {
                String id = bone.getName();
                if (id.startsWith("v__")) {
                    var slots = id.split("__");
                    modules.computeIfAbsent(slots[1] + "/" + slots[2], key -> new ArrayList<>()).add(bone);
                    bone.setHidden(true);
                } else if (id.startsWith("blink__")) {
                    var slots = id.split("__");
                    lids.computeIfAbsent(slots[1], key -> new ArrayList<>())
                            .add(new Lid(bone, slots[2].equals("l") ? 0 : .22f));
                    bone.setHidden(true);
                }
            }
        }

        void show(NpcAppearance appearance) {
            if (appearance.equals(displayed)) return;
            for (var bone : visible) bone.setHidden(true);
            visible.clear();
            if (displayed != null) {
                for (var lid : lids(displayed.face())) lid.bone().setHidden(true);
            }
            show("face", appearance.face());
            show("hair", appearance.visibleHair());
            show("outfit", appearance.outfit());
            show("beard", appearance.beard());
            show("headwear", appearance.headwear());
            for (String accessory : appearance.accessories()) show("acc", accessory);
            displayed = appearance;
        }

        private void show(String slot, String variant) {
            var bones = modules.getOrDefault(slot + "/" + variant, List.of());
            for (var bone : bones) bone.setHidden(false);
            visible.addAll(bones);
        }

        List<Lid> lids(String face) { return lids.getOrDefault(face, List.of()); }
    }

    public static void initialize() {
        EntityRendererRegistry.register(com.witchersbestiary.quest.StoryNpcSpawns.TYPE,
                context -> new GeoEntityRenderer<>(context, new StoryNpcModel()));
    }

    private static Map<String, Identifier> resources(String folder, String extension) {
        return Map.of("male", Identifier.of("witchersbestiary", folder + "story_npc_male" + extension),
                "female", Identifier.of("witchersbestiary", folder + "story_npc_female" + extension));
    }

    @Override public Identifier getModelResource(StoryNpcEntity entity) { return GEOMETRIES.get(entity.appearance().body()); }
    @Override public Identifier getTextureResource(StoryNpcEntity entity) { return TEXTURES.get(entity.appearance().body()); }
    @Override public Identifier getAnimationResource(StoryNpcEntity entity) { return MOTION; }

    @Override public void setCustomAnimations(StoryNpcEntity entity, long instance, AnimationState<StoryNpcEntity> state) {
        super.setCustomAnimations(entity, instance, state);
        var appearance = entity.appearance();
        var processor = getAnimationProcessor();
        var root = processor.getBone("root");
        var rig = rigs.get(appearance.body());
        if (rig == null || rig.root != root) {
            rig = new Rig(root, processor.getRegisteredBones());
            rigs.put(appearance.body(), rig);
        }
        rig.show(appearance);

        var neck = processor.getBone("neck");
        // Give the guard hood clearance above the collar during nods and turns.
        neck.setPosY(appearance.outfit().equals("guard") && (appearance.visibleHair().equals("hood") || appearance.headwear().equals("hood_dark_01")) ? .55f : 0);
        var gaze = state.getData(DataTickets.ENTITY_MODEL_DATA);
        neck.setRotX(gaze == null ? 0 : MathHelper.clamp(gaze.headPitch(), -28, 24) * MathHelper.RADIANS_PER_DEGREE);
        neck.setRotY(gaze == null ? 0 : MathHelper.clamp(gaze.netHeadYaw(), -47, 47) * MathHelper.RADIANS_PER_DEGREE);

        int offset = Math.floorMod(entity.getId() * 23, 103);
        float age = entity.age + state.getPartialTick() + offset;
        float breath = .48f + .38f * MathHelper.sin(age * .091f) + .09f * MathHelper.sin(age * .203f);
        float depth = MathHelper.clamp(1 - entity.groundSpeed() * 7, .23f, 1);
        var chest = processor.getBone("chest_breathe");
        chest.setScaleY(1 + breath * depth * .018f);
        chest.setScaleZ(1 + breath * depth * .037f);

        int cycle = (int) (age / 94);
        float blink = age % 94 - (12 + Math.floorMod(cycle * 41 + offset, 57));
        for (var lid : rig.lids(appearance.face())) {
            float t = blink - lid.delay();
            float closed = MathHelper.clamp(Math.min(t / 1.3f, (4.4f - t) / 1.7f), 0, 1);
            lid.bone().setHidden(closed < .12f);
            lid.bone().setScaleY(Math.max(.12f, closed));
        }
    }
}
