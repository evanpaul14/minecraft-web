package web.shim;

/**
 * The wasm module's entry point. The page runs the game client; the server worker runs the same module with
 * {@code --mcweb-server} first and gets the singleplayer server instead (see {@link ServerWorker}).
 */
public final class Boot {
    private Boot() {}

    public static void main(String[] args) throws Exception {
        boolean server = args.length > 0 && "--mcweb-server".equals(args[0]);
        // Before anything touches the file system: worlds and options persist in IndexedDB (harness/persist.js).
        Persist.install(server);
        if (!server) Persist.restore();
        if (!server) WebAssets.install(); // sounds.json, fonts; sound files on demand (harness/assets.js)
        // Netty's default "adaptive" allocator (built in ByteBufUtil.<clinit>) needs its MPSC recycler queues, which the web
        // build replaces with ConcurrentLinkedQueue (ClassCastException). Packets to and from the worker use plain heap buffers.
        System.setProperty("io.netty.allocator.type", "unpooled");
        if (server) {
            ServerWorker.main(java.util.Arrays.copyOfRange(args, 1, args.length));
        } else {
            net.minecraft.client.main.Main.main(args);
        }
    }
}
