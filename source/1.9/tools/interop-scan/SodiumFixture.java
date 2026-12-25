import java.io.OutputStream;
import java.net.JarURLConnection;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Offline identity check before SodiumMeshConformance initializes any Sodium class.
 * Digests identify test fixtures only. They do not authorize runtime adapters.
 */
public final class SodiumFixture {
    private static final String ROOT = "net/caffeinemc/mods/sodium/client/";
    private static final String CHUNK = ROOT + "render/chunk/";
    private static final String BASE = "17fdb8240670d069e9bb4d00cd3d17afe28ea3f7ea7daf27fd32844f302516e7a889686429db81f2c7b73ad4afce703cac8963a8c3943cfebf45d2c570bd8256";
    private static final String SAMPLE = "3b1b7f8616e65abeff433f7f104b58aa23ae8dc600452bbf44fc31fa384732a5d006df332dfb9784cf2a2eac220fc48ebc7547c023ad564f404a034b4b20fdb5";

    public static void main(String[] args) throws Exception {
        var resources = SodiumFixture.class.getClassLoader().getResources(CHUNK + "RenderSectionManager.class");
        if (!resources.hasMoreElements()) throw new IllegalArgumentException("Missing Sodium fixture");
        var resource = resources.nextElement();
        if (resources.hasMoreElements() || !(resource.openConnection() instanceof JarURLConnection jar)
                || !"file".equals(jar.getJarFileURL().getProtocol()))
            throw new IllegalArgumentException("Use exactly one local Sodium jar");
        var digest = MessageDigest.getInstance("SHA-512");
        try (var in = new DigestInputStream(jar.getJarFileURL().openStream(), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        String hash = HexFormat.of().formatHex(digest.digest());
        String version = switch (hash) {
            case BASE -> "0.8.12";
            case SAMPLE -> throw new IllegalArgumentException("Unverified Sodium 0.8.15");
            default -> throw new IllegalArgumentException("Unexpected Sodium SHA-512 " + hash);
        };
        System.out.println("Sodium " + version + "+mc1.21.11 " + hash);
    }

    static void hooks() throws Exception {
        hook("RenderSectionManager", "onSectionRemoved", "(III)V");
        hook("RenderSectionManager", "destroy", "()V");
        hook("RenderSectionManager", "renderLayer", "(L" + CHUNK + "ChunkRenderMatrices;L" + CHUNK
                + "terrain/TerrainRenderPass;DDDL" + ROOT + "util/FogParameters;Lnet/minecraft/class_12137;)V");
        hook("region/RenderRegionManager", "uploadResults", "(L" + ROOT + "gl/device/CommandList;Ljava/util/Collection;)V");
    }

    private static void hook(String owner, String name, String descriptor) throws Exception {
        var type = Class.forName((CHUNK + owner).replace('/', '.'), false, SodiumFixture.class.getClassLoader());
        for (var method : type.getDeclaredMethods()) {
            if (method.getName().equals(name) && !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    && java.lang.invoke.MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                            .descriptorString().equals(descriptor)) return;
        }
        throw new NoSuchMethodException(owner + "." + name + descriptor);
    }
}
