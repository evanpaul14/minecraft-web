package web.probe;

import net.minecraft.core.registries.Registries;

public class Probe {
    public static void main(String[] args) {
        try {
            System.out.println("DIMENSION=" + Registries.DIMENSION);
            System.out.println("ACTIVITY=" + Registries.ACTIVITY);
            System.out.println("ROOT=" + Registries.ROOT_REGISTRY_NAME);
        } catch (Throwable t) {
            System.out.println("threw " + t);
            t.printStackTrace();
        }
        net.minecraft.client.main.Main.main(args);
    }
}
