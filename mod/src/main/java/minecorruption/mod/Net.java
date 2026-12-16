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

    /** Client to server: the player pressed Enter. */
    public record Input(BlockPos pos, boolean debugger, String line) implements CustomPacketPayload {
        public static final Type<Input> TYPE = new Type<>(Minecorruption.id("input"));
        public static final StreamCodec<ByteBuf, Input> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Input::pos, ByteBufCodecs.BOOL, Input::debugger,
                ByteBufCodecs.stringUtf8(MAX_LINE), Input::line, Input::new);

        @Override public Type<Input> type() { return TYPE; }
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
        PayloadTypeRegistry.serverboundPlay().register(Input.TYPE, Input.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Close.TYPE, Close.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(Input.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (payload.debugger()) {
                DebugSessions.input(player, payload.pos(), payload.line());
            } else if (player.level().isLoaded(payload.pos())
                    && player.level().getBlockEntity(payload.pos()) instanceof ComputerBlockEntity computer) {
                computer.terminalInput(player, payload.line());
            }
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
