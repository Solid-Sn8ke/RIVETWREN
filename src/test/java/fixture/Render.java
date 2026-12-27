package fixture;

import java.awt.Component;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

import ghidra.app.decompiler.component.DecompilerPanel;

import static fixture.StockCheck.*;

/** Repaint only this test's own Swing components. No display capture, Robot or OS input. */
final class Render {
    private Render() {}

    static void capture(Component bar, DecompilerPanel panel) throws Exception {
        edt(() -> {
            Path images = Files.createDirectory(Path.of("renders"));
            var root = SwingUtilities.getRootPane(bar).getContentPane();
            check(SwingUtilities.isDescendingFrom(panel, root), "Expected the same tool for both views");
            save(root, images.resolve("tool.png"));
            save(bar, images.resolve("bar.png"));
            var image = save(panel, images.resolve("function.png"));
            int color = panel.getFieldPanel().getSelectionColor().getRGB();
            int count = 0;
            for (int y = 0; y < image.getHeight(); ++y) {
                for (int x = 0; x < image.getWidth(); ++x) {
                    if (image.getRGB(x, y) == color) {
                        count++;
                    }
                }
            }
            check(count > 30, "The active span was not painted in the host selection color");
            System.out.println("PASS active span rendered with host selection color (" + count + " pixels)");
            return null;
        });
    }

    static void small(Component bar, String name) throws Exception {
        edt(() -> {
            save(bar, Path.of("renders", name + ".png"));
            return null;
        });
    }

    private static BufferedImage save(Component c, Path file) throws IOException {
        check(c.isShowing(), "Cannot render hidden component");
        int scale = 2;
        var pixels = new BufferedImage(scale * c.getWidth(), scale * c.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = pixels.createGraphics();
        try {
            g.scale(scale, scale);
            c.paint(g);
        }
        finally {
            g.dispose();
        }
        check(ImageIO.write(pixels, "png", file.toFile()), "No PNG writer");
        System.out.println("Rendered " + file + " (" + c.getWidth() + " x " + c.getHeight() + " logical pixels)");
        return pixels;
    }
}