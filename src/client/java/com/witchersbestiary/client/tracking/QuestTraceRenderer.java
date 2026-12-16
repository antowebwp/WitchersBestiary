package com.witchersbestiary.client.tracking;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

final class QuestTraceRenderer {
    record Target(BlockPos pos, UUID id, boolean upper, boolean inspectable, boolean outline,
                  boolean sneak, String verb, Text name) {
        static Target read(JsonObject row) {
            var name = row.getAsJsonObject("name");
            return new Target(QuestTraceRenderer.pos(row), UUID.fromString(row.get("id").getAsString()), flag(row, "tallDoor"),
                    flag(row, "inspectable"), flag(row, "outline"), flag(row, "sneak"), row.get("verb").getAsString(),
                    Text.translatableWithFallback(name.get("key").getAsString(), name.get("fallback").getAsString()));
        }

        private static boolean flag(JsonObject row, String key) {
            return row.has(key) && row.get(key).getAsBoolean();
        }

        boolean matches(BlockPos hit) {
            return pos.equals(hit) || upper && pos.up().equals(hit);
        }
    }

    static BlockPos pos(JsonObject row) {
        return new BlockPos(row.get("x").getAsInt(), row.get("y").getAsInt(), row.get("z").getAsInt());
    }

    static Target aimed(MinecraftClient client, List<Target> targets) {
        if (client.player == null || !(client.crosshairTarget instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) return null;
        return targets.stream().filter(target -> target.matches(hit.getBlockPos())
                && client.player.getEyePos().squaredDistanceTo(target.pos().toCenterPos()) <= 4.5 * 4.5)
                .findFirst().orElse(null);
    }

    static void hint(MinecraftClient client, DrawContext draw, List<Target> targets, int width, int height) {
        var target = aimed(client, targets);
        if (target == null) return;
        String prefix = "quest.witchersbestiary.";
        var caption = Text.translatable(prefix + (target.sneak() ? "context_sneak" : "context"), target.name(),
                Text.translatable(prefix + "action." + target.verb()));
        var rows = client.textRenderer.wrapLines(caption, Math.min(width - 18, 250));
        int y = height / 2 + 15;
        for (var row : rows) {
            int rowWidth = client.textRenderer.getWidth(row);
            int x = (width - rowWidth) / 2;
            draw.fill(x - 4, y - 2, x + rowWidth + 4, y + 9, 0xd21b1711);
            draw.drawTextWithShadow(client.textRenderer, row, x, y, 0xffffe0a2);
            y += 11;
        }
    }

    static void render(WorldRenderContext context, List<Target> targets, float tick) {
        var client = MinecraftClient.getInstance();
        var matrix = context.matrixStack();
        if (client.world == null || matrix == null || targets.stream().noneMatch(Target::outline)) return;
        var camera = context.camera().getPos();
        var vertices = Tessellator.getInstance().begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES);
        boolean added = false;
        float pulse = .78f + .19f * (float) Math.sin(tick * .15);
        for (var target : targets) {
            if (!target.outline()) continue;
            var pos = target.pos();
            var state = client.world.getBlockState(pos);
            var shape = state.getOutlineShape(client.world, pos);
            if (shape.isEmpty()) continue;
            var box = QuestPropRenderer.outline(pos, state, shape.getBoundingBox());
            if (target.upper()) {
                var upper = client.world.getBlockState(pos.up()).getOutlineShape(client.world, pos.up());
                if (!upper.isEmpty()) box = box.union(upper.getBoundingBox().offset(0, 1, 0));
            }
            box = box.offset(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
            WorldRenderer.drawBox(matrix, vertices, box.expand(.018), 1f, .78f, .32f, pulse);
            WorldRenderer.drawBox(matrix, vertices, box.expand(.037), 1f, .41f, .10f, pulse * .44f);
            added = true;
        }
        if (added) RenderLayer.getLines().draw(vertices.end());
        else vertices.endNullable();
    }

    private QuestTraceRenderer() {}
}
