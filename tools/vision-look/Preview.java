import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * The app's own drawing code (DeviceView, MiniDevice, the crown, the bar's vectors) run on the PC over a Java2D stand-in for
 * android.graphics (shim/). Arguments: out-folder, a 16:9 guest picture, the res/drawable folder. See render.py.
 */
public class Preview {
    static final Context CTX = new Context();
    static final float D = 3.75f;                      // the S25 Ultra's density

    public static void main(String[] a) throws Exception {
        String out = a[0];
        Bitmap room = new Bitmap(thumb(ImageIO.read(new File(a[1]))));
        com.asoft.ios.Scenes.run(out, room);
        for (String name : new String[] {"goggles", "head", "home", "power", "pin", "touch", "off"}) {
            String xml = new String(Files.readAllBytes(new File(a[2], "ic_bar_" + name + ".xml").toPath()), "UTF-8");
            icon(xml, 24, new File(out, "icon-" + name + "-1x.png"));
            icon(xml, 96, new File(out, "icon-" + name + "-4x.png"));
        }
    }

    /** The guest's picture as HostedThumb keeps it: 300 px across. */
    static BufferedImage thumb(BufferedImage in) {
        int w = 300, h = Math.round(300f * in.getHeight() / in.getWidth());
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = o.createGraphics();
        g.drawImage(in.getScaledInstance(w, h, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        return o;
    }

    /** A vector drawable's paths, white on transparent, at @size px. */
    static void icon(String xml, int size, File to) throws Exception {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(size / 24.0, size / 24.0);
        g.setColor(java.awt.Color.WHITE);
        Matcher m = Pattern.compile("<path(.*?)/>", Pattern.DOTALL).matcher(xml);
        while (m.find()) {
            String tag = m.group(1);
            Path2D p = SvgPath.parse(attr(tag, "pathData"));
            if (attr(tag, "fillColor") != null) {
                g.fill(p);
            }
            String sw = attr(tag, "strokeWidth");
            if (sw != null) {
                int cap = "round".equals(attr(tag, "strokeLineCap")) ? BasicStroke.CAP_ROUND : BasicStroke.CAP_BUTT;
                int join = "round".equals(attr(tag, "strokeLineJoin")) ? BasicStroke.JOIN_ROUND : BasicStroke.JOIN_MITER;
                g.setStroke(new BasicStroke(Float.parseFloat(sw), cap, join));
                g.draw(p);
            }
        }
        g.dispose();
        ImageIO.write(img, "png", to);
    }

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }
}
