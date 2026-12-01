package vesper.cosmetics;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/** Import the desktop wardrobe's cape atlas or 10:16 design from the phone's pack folder. */
public final class MobileCape {
    private MobileCape() {}

    public static void equip(Path png) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(png)))) {
            in.mark(32);
            if (in.readLong() != 0x89504E470D0A1A0AL || in.readInt() != 13 || in.readInt() != 0x49484452)
                throw new IOException("Choose a PNG cape");
            int width = in.readInt(), height = in.readInt();
            if (width < 1 || height < 1 || width > 2048 || height > 2048)
                throw new IOException("Cape dimensions must be 1–2048 pixels");
            boolean atlas = width == 2 * height && width % 64 == 0;
            if (!atlas && width * 16 != height * 10)
                throw new IOException("Use a 10:16 design or a 64×32 cape atlas");
            in.reset();
            try (NativeImage image = NativeImage.read(in)) {
                int inset = atlas ? width / 64 : 0;
                int w = atlas ? 10 * inset : width, h = atlas ? 16 * inset : height;
                byte[] pixels = new byte[20 * 32 * 3];
                int i = 0;
                for (int y = 0; y < 32; y++) {
                    for (int x = 0; x < 20; x++) {
                        int rgb = image.getPixel(inset + (2*x+1)*w/40, inset + (2*y+1)*h/64);
                        if ((rgb >>> 24) < 128) rgb = 0x201c29;
                        pixels[i++] = (byte)(rgb >> 16);
                        pixels[i++] = (byte)(rgb >> 8);
                        pixels[i++] = (byte)rgb;
                    }
                }
                Wardrobe.set("customPixels", Base64.getEncoder().encodeToString(pixels));
                if (!"custom".equals(Closet.slot(Wardrobe.selected(), "Capes")))
                    Wardrobe.set("style", Closet.toggle(Wardrobe.selected(), Closet.byId.get("custom")));
            }
        }
    }
}
