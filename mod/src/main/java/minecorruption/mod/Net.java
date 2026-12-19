package minecorruption.mod;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * The terminal protocol. The client is a dumb terminal: the server sends text, the
 * client sends back whole lines. {@code debugger} says which of the two terminals a
 * message belongs to: the block's own, or the player's debugger session on a copy.
 */
public final class Net {
    private static final int CHUNK = 16_000;
    public static final int MAX_LINE = 1024;

    /** Server to client: show a terminal with this text, replacing any already open. */
    public record Open(BlockPos pos, boolean debugger, String title, String text) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(Minecorruption.id("open"));
        public static final StreamCodec<ByteBuf, Open> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Open::pos, ByteBufCodecs.BOOL, Open::debugger,
                ByteBufCodecs.STRING_UTF8, Open::title, ByteBufCodecs.STRING_UTF8, Open::text, Open::new);

        @Override public Type<Open> type() { return TYPE; }
    }

    /** Server to client: more text for an open terminal. */
    public record Output(BlockPos pos, boolean debugger, String text) implements CustomPacketPayload {
        public static final Type<Output> TYPE = new Type<>(Minecorruption.id("output"));
        public static final StreamCodec<ByteBuf, Output> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Output::pos, ByteBufCodecs.BOOL, Output::debugger,
                ByteBufCodecs.STRING_UTF8, Output::text, Output::new);

        @Override public Type<Output> type() { return TYPE; }
    }

    /** Server to client: the state of a debugger session (an encoded DebugView), for the panes. */
    public record View(BlockPos pos, byte[] data) implements CustomPacketPayload {
        public static final Type<View> TYPE = new Type<>(Minecorruption.id("view"));
        public static final StreamCodec<ByteBuf, View> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, View::pos, ByteBufCodecs.byteArray(32_000), View::data, View::new);

        @Override public Type<View> type() { return TYPE; }
    }

    /** Server to client: open the program editor on a computer the player may program. */
    public record OpenEditor(BlockPos pos, String title, String source, String hints, String secret) implements CustomPacketPayload {
        public static final Type<OpenEditor> TYPE = new Type<>(Minecorruption.id("open_editor"));
        public static final StreamCodec<ByteBuf, OpenEditor> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OpenEditor::pos, ByteBufCodecs.STRING_UTF8, OpenEditor::title,
                ByteBufCodecs.stringUtf8(ComputerBlockEntity.MAX_SOURCE), OpenEditor::source,
                ByteBufCodecs.stringUtf8(ComputerBlockEntity.MAX_HINTS), OpenEditor::hints,
                ByteBufCodecs.stringUtf8(ComputerBlockEntity.MAX_SECRET), OpenEditor::secret, OpenEditor::new);

        @Override public Type<OpenEditor> type() { return TYPE; }
    }

    /** Client to server: assemble this and, if it is sound, install it. */
    public record SaveProgram(BlockPos pos, String source, String hints, String secret) implements CustomPacketPayload {
        public static final Type<SaveProgram> TYPE = new Type<>(Minecorruption.id("save_program"));
        public static final StreamCodec<ByteBuf, SaveProgram> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SaveProgram::pos,
                ByteBufCodecs.stringUtf8(ComputerBlockEntity.MAX_SOURCE), SaveProgram::source,
                ByteBufCodecs.stringUtf8(ComputerBlockEntity.MAX_HINTS), SaveProgram::hints,
                ByteBufCodecs.stringUtf8(ComputerBlockEntity.MAX_SECRET), SaveProgram::secret, SaveProgram::new);

        @Override public Type<SaveProgram> type() { return TYPE; }
    }

    /** Server to client: what happened to a SaveProgram. {@code line} is the source line at fault, or 0. */
    public record EditorResult(BlockPos pos, boolean ok, int line, String message) implements CustomPacketPayload {
        public static final Type<EditorResult> TYPE = new Type<>(Minecorruption.id("editor_result"));
        public static final StreamCodec<ByteBuf, EditorResult> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, EditorResult::pos, ByteBufCodecs.BOOL, EditorResult::ok,
                ByteBufCodecs.VAR_INT, EditorResult::line, ByteBufCodecs.STRING_UTF8, EditorResult::message, EditorResult::new);

        @Override public Type<EditorResult> type() { return TYPE; }
    }

    /** Client to server: the player pressed Enter. */
    public record Input(BlockPos pos, boolean debugger, String line) implements CustomPacketPayload {
        public static final Type<Input> TYPE = new Type<>(Minecorruption.id("input"));
        public static final StreamCodec<ByteBuf, Input> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Input::pos, ByteBufCodecs.BOOL, Input::debugger,
                ByteBufCodecs.stringUtf8(MAX_LINE), Input::line, Input::new);

        @Override public Type<Input> type() { return TYPE; }
    }

    /** Client to server: the player pressed the terminal's Reboot button. */
    public record Reboot(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Reboot> TYPE = new Type<>(Minecorruption.id("reboot"));
        public static final StreamCodec<ByteBuf, Reboot> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Reboot::pos, Reboot::new);

        @Override public Type<Reboot> type() { return TYPE; }
    }

    /** Client to server: the player pressed the terminal's Eject button. */
    public record Eject(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Eject> TYPE = new Type<>(Minecorruption.id("eject"));
        public static final StreamCodec<ByteBuf, Eject> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Eject::pos, Eject::new);

        @Override public Type<Eject> type() { return TYPE; }
    }

    /** Client to server, from the editor: assemble this and write it onto the disk in the drive. */
    public record WriteDisk(BlockPos pos, String source) implements CustomPacketPayload {
        public static final Type<WriteDisk> TYPE = new Type<>(Minecorruption.id("write_disk"));
        public static final StreamCodec<ByteBuf, WriteDisk> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, WriteDisk::pos, ByteBufCodecs.stringUtf8(ComputerBlockEntity.MAX_SOURCE), WriteDisk::source, WriteDisk::new);

        @Override public Type<WriteDisk> type() { return TYPE; }
    }

    /** Client to server, from the editor: lock the drive, or unlock it. */
    public record DriveLock(BlockPos pos) implements CustomPacketPayload {
        public static final Type<DriveLock> TYPE = new Type<>(Minecorruption.id("drive_lock"));
        public static final StreamCodec<ByteBuf, DriveLock> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, DriveLock::pos, DriveLock::new);

        @Override public Type<DriveLock> type() { return TYPE; }
    }

    /** Client to server, from the editor: switch what a debugger on this computer starts from. */
    public record DebugMode(BlockPos pos) implements CustomPacketPayload {
        public static final Type<DebugMode> TYPE = new Type<>(Minecorruption.id("debug_mode"));
        public static final StreamCodec<ByteBuf, DebugMode> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, DebugMode::pos, DebugMode::new);

        @Override public Type<DebugMode> type() { return TYPE; }
    }

    /** Client to server: the terminal was closed. */
    public record Close(BlockPos pos, boolean debugger) implements CustomPacketPayload {
        public static final Type<Close> TYPE = new Type<>(Minecorruption.id("close"));
        public static final StreamCodec<ByteBuf, Close> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Close::pos, ByteBufCodecs.BOOL, Close::debugger, Close::new);

        @Override public Type<Close> type() { return TYPE; }
    }

    private Net() {}

    static void init() {
        PayloadTypeRegistry.clientboundPlay().register(Open.TYPE, Open.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Output.TYPE, Output.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(View.TYPE, View.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpenEditor.TYPE, OpenEditor.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(EditorResult.TYPE, EditorResult.CODEC);
        // a whole program is bigger than an ordinary client-to-server message may be
        PayloadTypeRegistry.serverboundPlay().registerLarge(SaveProgram.TYPE, SaveProgram.CODEC, 200_000);
        PayloadTypeRegistry.serverboundPlay().register(Input.TYPE, Input.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Close.TYPE, Close.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Reboot.TYPE, Reboot.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Eject.TYPE, Eject.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DriveLock.TYPE, DriveLock.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DebugMode.TYPE, DebugMode.CODEC);
        PayloadTypeRegistry.serverboundPlay().registerLarge(WriteDisk.TYPE, WriteDisk.CODEC, 200_000);

        ServerPlayNetworking.registerGlobalReceiver(Input.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (payload.debugger()) {
                DebugSessions.input(player, payload.pos(), payload.line());
            } else if (player.level().isLoaded(payload.pos())
                    && player.level().getBlockEntity(payload.pos()) instanceof ComputerBlockEntity computer) {
                computer.terminalInput(player, payload.line());
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(SaveProgram.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (player.level().isLoaded(payload.pos())
                    && player.level().getBlockEntity(payload.pos()) instanceof ComputerBlockEntity computer) {
                computer.program(player, payload.source(), payload.hints(), payload.secret());
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(Reboot.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (player.level().isLoaded(payload.pos())
                    && player.level().getBlockEntity(payload.pos()) instanceof ComputerBlockEntity computer) {
                computer.requestReboot(player);
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(Eject.TYPE, (payload, context) -> {
            if (computer(context.player(), payload.pos()) instanceof ComputerBlockEntity computer) computer.ejectDisk(context.player());
        });
        ServerPlayNetworking.registerGlobalReceiver(DriveLock.TYPE, (payload, context) -> {
            if (computer(context.player(), payload.pos()) instanceof ComputerBlockEntity computer) computer.toggleDriveLock(context.player());
        });
        ServerPlayNetworking.registerGlobalReceiver(DebugMode.TYPE, (payload, context) -> {
            if (computer(context.player(), payload.pos()) instanceof ComputerBlockEntity computer) computer.toggleDebugMode(context.player());
        });
        ServerPlayNetworking.registerGlobalReceiver(WriteDisk.TYPE, (payload, context) -> {
            if (computer(context.player(), payload.pos()) instanceof ComputerBlockEntity computer) computer.programToDisk(context.player(), payload.source());
        });
        ServerPlayNetworking.registerGlobalReceiver(Close.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (payload.debugger()) {
                DebugSessions.close(player);
            } else if (player.level().isLoaded(payload.pos())
                    && player.level().getBlockEntity(payload.pos()) instanceof ComputerBlockEntity computer) {
                computer.closeTerminal(player);
            }
        });
    }

    private static ComputerBlockEntity computer(ServerPlayer player, BlockPos pos) {
        return player.level().isLoaded(pos) && player.level().getBlockEntity(pos) instanceof ComputerBlockEntity computer ? computer : null;
    }

    static void open(ServerPlayer player, BlockPos pos, boolean debugger, String title, String text) {
        String first = text.length() > CHUNK ? text.substring(0, CHUNK) : text;
        ServerPlayNetworking.send(player, new Open(pos, debugger, title, first));
        if (text.length() > CHUNK) output(player, pos, debugger, text.substring(CHUNK));
    }

    static void output(ServerPlayer player, BlockPos pos, boolean debugger, String text) {
        for (int i = 0; i < text.length(); i += CHUNK) {
            ServerPlayNetworking.send(player, new Output(pos, debugger, text.substring(i, Math.min(text.length(), i + CHUNK))));
        }
    }
}
