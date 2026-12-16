package com.witchersbestiary.quest;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Set;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.command.argument.UuidArgumentType;
import net.minecraft.server.command.ServerCommandSource;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

final class QuestPartyCommands {
    private static final Set<String> SUCCESS = Set.of("created", "invited", "joined", "declined",
            "transferred", "left", "disbanded", "abandoned", "recovery_queued", "run_joined", "run_left");

    static LiteralArgumentBuilder<ServerCommandSource> command() {
        var root = literal("wbparty");
        for (var name : new String[]{"create", "leave", "disband", "list", "status"})
            root.then(literal(name).executes(ctx -> self(ctx, name)));
        for (var name : new String[]{"invite", "accept", "decline", "transfer"})
            root.then(literal(name).then(argument("player", EntityArgumentType.player())
                    .executes(ctx -> target(ctx, name))));
        var invite = argument("id", UuidArgumentType.uuid());
        for (var action : new String[]{"accept", "decline"})
            invite.then(literal(action).executes(ctx -> {
                var player = ctx.getSource().getPlayerOrThrow();
                var result = service(ctx).dialogue.answerInvitation(player,
                        UuidArgumentType.getUuid(ctx, "id"), action.equals("accept"));
                player.sendMessage(QuestServer.message("coop_" + result), true);
                return SUCCESS.contains(result) ? Command.SINGLE_SUCCESS : 0;
            }));
        root.then(literal("invitation").then(invite));
        root.then(literal("quest")
                .then(literal("join").executes(ctx -> feedback(ctx,
                        service(ctx).membership(ctx.getSource().getPlayerOrThrow(), true))))
                .then(literal("leave").executes(ctx -> feedback(ctx,
                        service(ctx).membership(ctx.getSource().getPlayerOrThrow(), false)))));
        return root.then(literal("debug").requires(source -> source.hasPermissionLevel(2))
                .then(literal("inspect").then(argument("party", UuidArgumentType.uuid()).executes(QuestPartyCommands::inspect)))
                .then(literal("offer").then(argument("player", EntityArgumentType.player())
                        .then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx -> {
                            var service = service(ctx);
                            var player = EntityArgumentType.getPlayer(ctx, "player");
                            var quest = IdentifierArgumentType.getIdentifier(ctx, "quest").toString();
                            ctx.getSource().sendFeedback(() -> service.partyOffer(player, quest), false);
                            return Command.SINGLE_SUCCESS;
                        }))))
                .then(literal("transfer").then(argument("party", UuidArgumentType.uuid())
                        .then(argument("member", UuidArgumentType.uuid()).executes(ctx -> {
                            var service = service(ctx);
                            var party = service.parties.byId(UuidArgumentType.getUuid(ctx, "party"));
                            return feedback(ctx, party == null ? "no_party"
                                    : service.parties.transfer(party, UuidArgumentType.getUuid(ctx, "member")));
                        }))))
                .then(literal("recover").then(argument("party", UuidArgumentType.uuid())
                        .then(argument("quest", IdentifierArgumentType.identifier())
                                .then(argument("tag", StringArgumentType.word()).executes(ctx ->
                                        feedback(ctx, service(ctx).recoverPartyEnemy(ctx.getSource().getServer(),
                                                UuidArgumentType.getUuid(ctx, "party"),
                                                IdentifierArgumentType.getIdentifier(ctx, "quest").toString(),
                                                StringArgumentType.getString(ctx, "tag"))
                                                ? "recovery_queued" : "cannot_recover"))))))
                .then(literal("abandon").then(argument("party", UuidArgumentType.uuid())
                        .then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx ->
                                feedback(ctx, service(ctx).abandonParty(ctx.getSource().getServer(),
                                        UuidArgumentType.getUuid(ctx, "party"),
                                        IdentifierArgumentType.getIdentifier(ctx, "quest").toString())
                                        ? "abandoned" : "no_run"))))));
    }

    private static int self(CommandContext<ServerCommandSource> ctx, String action) throws CommandSyntaxException {
        var actor = ctx.getSource().getPlayerOrThrow().getUuid();
        var service = service(ctx);
        return switch (action) {
            case "create" -> feedback(ctx, service.parties.create(actor, System.currentTimeMillis()));
            case "leave" -> feedback(ctx, service.parties.leave(actor, System.currentTimeMillis()));
            case "disband" -> feedback(ctx, service.parties.disband(actor));
            default -> status(ctx, service, service.parties.of(actor));
        };
    }

    private static int target(CommandContext<ServerCommandSource> ctx, String action) throws CommandSyntaxException {
        var actor = ctx.getSource().getPlayerOrThrow();
        var target = EntityArgumentType.getPlayer(ctx, "player");
        var parties = service(ctx).parties;
        var id = actor.getUuid();
        var other = target.getUuid();
        long now = System.currentTimeMillis();
        String result = switch (action) {
            case "invite" -> parties.invite(id, other, now);
            case "accept" -> parties.respond(id, other, true, now);
            case "decline" -> parties.respond(id, other, false, now);
            case "transfer" -> parties.transfer(id, other);
            default -> throw new IllegalArgumentException(action);
        };
        if (SUCCESS.contains(result)) target.sendMessage(QuestServer.message("party_notice_" + result, actor.getName()));
        return feedback(ctx, result);
    }

    private static QuestServer service(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        return QuestServer.service(ctx.getSource().getServer());
    }

    private static int inspect(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        var service = service(ctx);
        return status(ctx, service, service.parties.byId(UuidArgumentType.getUuid(ctx, "party")));
    }

    private static int status(CommandContext<ServerCommandSource> ctx, QuestServer service, QuestParties.Party party) {
        if (party == null) return feedback(ctx, "no_party");
        ctx.getSource().sendFeedback(() -> service.partyStatus(party, ctx.getSource().getServer()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int feedback(CommandContext<ServerCommandSource> ctx, String result) {
        if (SUCCESS.contains(result)) {
            ctx.getSource().sendFeedback(() -> QuestServer.message("party_" + result), false);
            return Command.SINGLE_SUCCESS;
        }
        ctx.getSource().sendError(QuestServer.message("party_" + result));
        return 0;
    }
}
