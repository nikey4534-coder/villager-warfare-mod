package com.villagerwarfare.campaign;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Registers the {@code /vw mission} command tree for starting, stopping, inspecting, leaving,
 * and previewing campaign missions.
 */
public final class CampaignCommands {
    private static final List<String> MISSION_SUGGESTIONS = List.of(
            MissionDefinition.MISSION1_ALIAS,
            MissionDefinition.MISSION1_ID
    );

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_MISSIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(MISSION_SUGGESTIONS, builder);

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("vw")
                        .then(Commands.literal("mission")
                                .then(Commands.literal("start")
                                        .requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .suggests(SUGGEST_MISSIONS)
                                                .executes(CampaignCommands::executeStart)))
                                .then(Commands.literal("stop")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(CampaignCommands::executeStop))
                                .then(Commands.literal("leave")
                                        .executes(CampaignCommands::executeLeave))
                                .then(Commands.literal("status")
                                        .executes(CampaignCommands::executeStatus))
                                .then(Commands.literal("preview")
                                        .requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .suggests(SUGGEST_MISSIONS)
                                                .executes(CampaignCommands::executePreview))))
        );
    }

    private static int executeStart(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String id = StringArgumentType.getString(context, "id");

        CampaignMissionManager.StartResult result =
                CampaignMissionManager.startMission(source.getServer(), player, id);
        return switch (result) {
            case STARTED -> 1;
            case UNKNOWN_MISSION -> {
                source.sendFailure(Component.translatable("campaign.villagerwarfare.unknown_mission", id));
                yield 0;
            }
            case MISSING_DIMENSION -> {
                source.sendFailure(Component.literal("Campaign dimension is unavailable."));
                yield 0;
            }
            case STRUCTURE_MISSING -> {
                source.sendFailure(Component.literal("One or more campaign structure templates are missing."));
                yield 0;
            }
        };
    }

    private static int executeStop(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (CampaignMissionManager.stopMission(source.getServer())) {
            source.sendSuccess(
                    () -> Component.translatable("campaign.villagerwarfare.stopped").withStyle(ChatFormatting.YELLOW),
                    true
            );
            return 1;
        }
        source.sendFailure(Component.translatable("campaign.villagerwarfare.no_active"));
        return 0;
    }

    private static int executeLeave(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        if (CampaignMissionManager.leaveMission(source.getServer(), player)) {
            source.sendSuccess(
                    () -> Component.translatable("campaign.villagerwarfare.left").withStyle(ChatFormatting.GREEN),
                    false
            );
            return 1;
        }
        source.sendFailure(Component.literal("You are not currently in the campaign dimension."));
        return 0;
    }

    private static int executeStatus(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        Optional<Component> status = CampaignMissionManager.getStatusComponent(source.getServer());
        if (status.isPresent()) {
            Component message = status.get();
            source.sendSuccess(() -> message, false);
            return 1;
        }
        source.sendFailure(Component.translatable("campaign.villagerwarfare.no_active"));
        return 0;
    }

    private static int executePreview(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String rawId = StringArgumentType.getString(context, "id");

        Optional<MissionDefinition> defOpt = MissionDefinition.load(source.getServer(), rawId);
        if (defOpt.isEmpty()) {
            source.sendFailure(Component.translatable("campaign.villagerwarfare.unknown_mission", rawId));
            return 0;
        }

        MissionDefinition definition = defOpt.get();
        BlockPos origin = player.blockPosition();
        boolean placed = MissionStructureLoader.placeMission(player.serverLevel(), origin, definition, true);
        if (!placed) {
            source.sendFailure(Component.literal("Failed to place preview: missing structure template."));
            return 0;
        }

        source.sendSuccess(
                () -> Component.translatable(
                        "campaign.villagerwarfare.preview_placed",
                        definition.id,
                        origin.getX(),
                        origin.getY(),
                        origin.getZ()
                ).withStyle(ChatFormatting.GREEN),
                true
        );
        return 1;
    }

    private CampaignCommands() {
    }
}
