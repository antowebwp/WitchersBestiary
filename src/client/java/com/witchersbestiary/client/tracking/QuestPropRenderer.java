package com.witchersbestiary.client.tracking;

import com.google.gson.JsonArray;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

public final class QuestPropRenderer {
    private static final List<String> MODELS = List.of("scratches", "drawing", "ledger", "cup",
            "wick", "note", "instructions", "letter", "draft", "toy", "workshop_notes");
    private static Map<BlockPos, Prop> props = Map.of();

    private record Prop(String model, BlockRotation rotation) {}

    static void initialize() {
        ModelLoadingPlugin.register(context -> context.addModels(MODELS.stream().map(QuestPropRenderer::id).toList()));
        WorldRenderEvents.AFTER_ENTITIES.register(QuestPropRenderer::render);
    }

    private static Identifier id(String model) {
        return Identifier.of("witchersbestiary", "block/quest_props/" + model);
    }

    static void clear() { props = Map.of(); }

    static void receive(JsonArray rows) {
        if (rows == null) {
            clear();
            return;
        }
        var next = new LinkedHashMap<BlockPos, Prop>();
        for (var element : rows) {
            var row = element.getAsJsonObject();
            var model = row.get("model").getAsString();
            int rotation = row.get("rotation").getAsInt();
            if (MODELS.contains(model) && rotation >= 0 && rotation < BlockRotation.values().length)
                next.put(QuestTraceRenderer.pos(row), new Prop(model, BlockRotation.values()[rotation]));
        }
        props = Map.copyOf(next);
    }

    public static boolean replacesBanner(BlockPos pos) {
        var prop = props.get(pos);
        if (prop == null || !prop.model().equals("drawing")) return false;
        var models = MinecraftClient.getInstance().getBakedModelManager();
        return models.getModel(id("drawing")) != models.getMissingModel();
    }

    private static void render(WorldRenderContext context) {
        var client = MinecraftClient.getInstance();
        if (props.isEmpty() || client.world == null || context.consumers() == null || context.matrixStack() == null) return;
        var camera = context.camera().getPos();
        var matrices = context.matrixStack();
        for (var row : props.entrySet()) {
            var pos = row.getKey();
            if (camera.squaredDistanceTo(pos.toCenterPos()) > 21 * 21) continue;
            var state = client.world.getBlockState(pos);
            var shape = state.getOutlineShape(client.world, pos);
            if (shape.isEmpty()) continue;
            var box = shape.getBoundingBox();
            var prop = row.getValue();
            int light = WorldRenderer.getLightmapCoordinates(client.world, pos);
            matrices.push();
            matrices.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
            switch (prop.model()) {
                case "drawing" -> {
                    var facing = drawingFacing(state);
                    var center = drawingCenter(box, facing);
                    matrices.translate(center.x, center.y, center.z);
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-facing.asRotation()));
                    draw(context, client, state, prop, light);
                }
                case "scratches" -> {
                    var facing = box.getLengthX() < box.getLengthZ() ? Direction.EAST : Direction.SOUTH;
                    var center = box.getCenter();
                    double depth = Math.min(box.getLengthX(), box.getLengthZ()) / 2 + .014;
                    for (var side : List.of(facing, facing.getOpposite())) {
                        matrices.push();
                        matrices.translate(center.x + side.getOffsetX() * depth, 1.16, center.z + side.getOffsetZ() * depth);
                        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-side.asRotation()));
                        draw(context, client, state, prop, light);
                        matrices.pop();
                    }
                }
                case "draft" -> {
                    var facing = prop.rotation().rotate(Direction.SOUTH);
                    matrices.translate(.5 + facing.getOffsetX() * .51, .64, .5 + facing.getOffsetZ() * .51);
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-facing.asRotation()));
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(75));
                    draw(context, client, state, prop, light);
                }
                default -> {
                    double surface = switch (prop.model()) {
                        case "wick" -> .015;
                        case "cup" -> .25;
                        case "note" -> box.getLengthY() > .25 ? .035 : box.maxY + .008;
                        default -> box.maxY + .008;
                    };
                    matrices.translate(.5, surface, .5);
                    float angle = -prop.rotation().rotate(Direction.SOUTH).asRotation();
                    if (prop.model().equals("ledger") || prop.model().equals("workshop_notes"))
                        angle = -state.getOrEmpty(Properties.HORIZONTAL_FACING).orElse(Direction.SOUTH).asRotation();
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(angle));
                    if (prop.model().equals("ledger") || prop.model().equals("workshop_notes")) {
                        matrices.translate(0, -.10, 0);
                        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(24));
                    }
                    draw(context, client, state, prop, light);
                }
            }
            matrices.pop();
        }
    }

    private static Direction drawingFacing(BlockState state) {
        return state.getOrEmpty(Properties.HORIZONTAL_FACING).orElse(Direction.EAST);
    }

    private static Vec3d drawingCenter(Box anchor, Direction facing) {
        // The original banner anchor is flush with the wall. The small frame fits inside its hitbox.
        return anchor.getCenter().add(facing.getOffsetX() * .045, 0, facing.getOffsetZ() * .045);
    }

    static Box outline(BlockPos pos, BlockState state, Box anchor) {
        if (!replacesBanner(pos)) return anchor;
        var facing = drawingFacing(state);
        var center = drawingCenter(anchor, facing);
        double x = facing.getAxis() == Direction.Axis.X ? .0625 : .375;
        double z = facing.getAxis() == Direction.Axis.Z ? .0625 : .375;
        return Box.of(center, x * 2, .75, z * 2);
    }

    private static void draw(WorldRenderContext context, MinecraftClient client, BlockState state, Prop prop, int light) {
        var models = client.getBakedModelManager();
        var model = models.getModel(id(prop.model()));
        if (model == models.getMissingModel()) return;
        var matrix = context.matrixStack();
        matrix.push();
        matrix.translate(-.5, -.5, -.5);
        client.getBlockRenderManager().getModelRenderer().render(matrix.peek(),
                context.consumers().getBuffer(RenderLayer.getCutout()), state, model,
                1, 1, 1, light, OverlayTexture.DEFAULT_UV);
        matrix.pop();
    }

    private QuestPropRenderer() {}
}
