import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Enough of SVG's path data for the bar's vectors: M L H V C S Q A Z, absolute and relative. */
final class SvgPath {
    static Path2D parse(String d) {
        List<String> t = new ArrayList<>();
        Matcher m = Pattern.compile("[A-Za-z]|-?(?:\\d*\\.\\d+|\\d+)").matcher(d);
        while (m.find()) t.add(m.group());
        Path2D.Double p = new Path2D.Double(Path2D.WIND_NON_ZERO);
        double x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0;
        char cmd = 'M';
        int i = 0;
        while (i < t.size()) {
            if (Character.isLetter(t.get(i).charAt(0))) cmd = t.get(i++).charAt(0);
            char u = Character.toUpperCase(cmd);
            boolean rel = cmd != u;
            double ox = rel ? x : 0, oy = rel ? y : 0;
            int n = u == 'Z' ? 0 : u == 'H' || u == 'V' ? 1 : u == 'C' ? 6 : u == 'S' || u == 'Q' ? 4 : u == 'A' ? 7 : 2;
            double[] v = new double[n];
            for (int k = 0; k < n; k++) v[k] = Double.parseDouble(t.get(i++));
            double ncx = Double.NaN, ncy = Double.NaN;
            switch (u) {
                case 'M': x = ox + v[0]; y = oy + v[1]; p.moveTo(x, y); sx = x; sy = y; cmd = rel ? 'l' : 'L'; break;
                case 'L': x = ox + v[0]; y = oy + v[1]; p.lineTo(x, y); break;
                case 'H': x = ox + v[0]; p.lineTo(x, y); break;
                case 'V': y = oy + v[0]; p.lineTo(x, y); break;
                case 'C': p.curveTo(ox + v[0], oy + v[1], ox + v[2], oy + v[3], ox + v[4], oy + v[5]);
                    ncx = ox + v[2]; ncy = oy + v[3]; x = ox + v[4]; y = oy + v[5]; break;
                case 'S': p.curveTo(2 * x - cx, 2 * y - cy, ox + v[0], oy + v[1], ox + v[2], oy + v[3]);
                    ncx = ox + v[0]; ncy = oy + v[1]; x = ox + v[2]; y = oy + v[3]; break;
                case 'Q': p.quadTo(ox + v[0], oy + v[1], ox + v[2], oy + v[3]); x = ox + v[2]; y = oy + v[3]; break;
                case 'A': arc(p, x, y, v[0], v[1], v[3] != 0, v[4] != 0, ox + v[5], oy + v[6]); x = ox + v[5]; y = oy + v[6]; break;
                default: p.closePath(); x = sx; y = sy; break;
            }
            cx = Double.isNaN(ncx) ? x : ncx;
            cy = Double.isNaN(ncy) ? y : ncy;
        }
        return p;
    }

    /** A circular arc (the bar's icons turn no ellipse). */
    private static void arc(Path2D p, double x0, double y0, double r, double ry, boolean large, boolean sweep, double x1, double y1) {
        double dx = (x0 - x1) / 2, dy = (y0 - y1) / 2, d2 = dx * dx + dy * dy;
        if (d2 == 0) return;
        r = Math.max(r, Math.sqrt(d2));
        double k = Math.sqrt(Math.max(0, r * r - d2) / d2) * (large != sweep ? 1 : -1);
        double cx = (x0 + x1) / 2 + k * dy, cy = (y0 + y1) / 2 - k * dx;
        double a0 = Math.atan2(y0 - cy, x0 - cx), a1 = Math.atan2(y1 - cy, x1 - cx), da = a1 - a0;
        if (sweep && da < 0) da += 2 * Math.PI;
        if (!sweep && da > 0) da -= 2 * Math.PI;
        p.append(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, -Math.toDegrees(a0), -Math.toDegrees(da), Arc2D.OPEN), true);
    }
}
