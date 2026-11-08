package web.shim;

/**
 * The wasm module's entry point. The page runs the game client; the server worker runs the same module with
 * {@code --mcweb-server} first and gets the singleplayer server instead (see {@link ServerWorker}).
 */
public final class Boot {
    private Boot() {}

    public static void main(String[] args) throws Exception {
        // Netty's default "adaptive" allocator (built in ByteBufUtil.<clinit>) needs its MPSC recycler queues, which the web
        // build replaces with ConcurrentLinkedQueue (ClassCastException). Packets to and from the worker use plain heap buffers.
        System.setProperty("io.netty.allocator.type", "unpooled");
        if (args.length > 0 && "--mcweb-server".equals(args[0])) {
            ServerWorker.main(java.util.Arrays.copyOfRange(args, 1, args.length));
        } else {
            net.minecraft.client.main.Main.main(args);
        }
    }
}
