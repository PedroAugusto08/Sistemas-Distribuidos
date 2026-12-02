package pacote;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import javax.swing.Icon;
import javax.swing.ImageIcon;

// Imagens das cartas desenhadas no próprio cliente; o servidor só envia o número do par (0 a 7).
final class Cartas {
    private static final Color[] CORES = {
        Color.decode("#e63946"), Color.decode("#2a9d8f"), Color.decode("#e9c46a"), Color.decode("#264653"),
        Color.decode("#8e44ad"), Color.decode("#f4a261"), Color.decode("#1d8348"), Color.decode("#2e86c1")};

    private Cartas() { }

    static Icon verso(int t) {
        BufferedImage img = new BufferedImage(t, t, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pincel(img, Color.decode("#5d6d7e"));
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, t / 2));
        FontMetrics fm = g.getFontMetrics();
        g.drawString("?", (t - fm.stringWidth("?")) / 2, (t + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
        return new ImageIcon(img);
    }

    static Icon frente(int par, int t) {
        BufferedImage img = new BufferedImage(t, t, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pincel(img, CORES[par % CORES.length]);
        g.setColor(Color.WHITE);
        double m = t * 0.18, c = t / 2.0, r = c - m;
        switch (par % 8) {
            case 0 -> g.fill(new Ellipse2D.Double(m, m, 2 * r, 2 * r));
            case 1 -> g.fill(new Rectangle2D.Double(m, m, 2 * r, 2 * r));
            case 2 -> g.fill(poligono(c, r, 3, r));
            case 3 -> g.fill(poligono(c, r, 4, r));
            case 4 -> g.fill(poligono(c, r, 10, r * 0.45)); // estrela: pontas alternam raio externo e interno
            case 5 -> g.fill(poligono(c, r, 6, r));
            case 6 -> {
                g.setStroke(new BasicStroke((float) (t * 0.22)));
                g.draw(new Line2D.Double(c, m, c, t - m));
                g.draw(new Line2D.Double(m, c, t - m, c));
            }
            default -> g.fill(poligono(c, r, 5, r));
        }
        g.dispose();
        return new ImageIcon(img);
    }

    private static Graphics2D pincel(BufferedImage img, Color fundo) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(fundo);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        return g;
    }

    private static Path2D poligono(double c, double externo, int vertices, double interno) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < vertices; i++) {
            double raio = i % 2 == 1 ? interno : externo;
            double angulo = Math.toRadians(-90 + i * 360.0 / vertices);
            double x = c + raio * Math.cos(angulo), y = c + raio * Math.sin(angulo);
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }
}
