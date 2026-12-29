package com.fourdan.launcher;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

final class Icons implements Icon {
    enum Type { USER, HOME, GRID, GEAR, CONSOLE, CLOUD, FOLDER, PLAY, STOP, BACK, LIST, MINIMIZE, CLOSE, GLOBE, PLUS, MORE, CHECK, CHEVRON, TRASH }

    private final Type type;
    private final int size;
    private final Color color;

    Icons(Type type, int size) { this(type, size, null); }
    Icons(Type type, int size, Color color) { this.type = type; this.size = size; this.color = color; }

    @Override public int getIconWidth() { return size; }
    @Override public int getIconHeight() { return size; }

    @Override public void paintIcon(Component c, Graphics g, int x, int y) {
        Graphics2D g2 = (Graphics2D) g.create();
        Color paint = color != null ? color : c == null ? Theme.text() : c.getForeground();
        draw(g2, type, x, y, size, paint);
        g2.dispose();
    }

    static void draw(Graphics2D source, Type type, double x, double y, double size, Color color) {
        Graphics2D g = (Graphics2D) source.create();
        Theme.smooth(g);
        g.translate(x, y);
        g.scale(size / 24.0, size / 24.0);
        g.setColor(color);
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (type) {
            case USER -> {
                g.fill(new Ellipse2D.Double(7.5, 2.5, 9, 9));
                Path2D body = new Path2D.Double();
                body.moveTo(3.5, 21);
                body.curveTo(3.5, 10.5, 20.5, 10.5, 20.5, 21);
                body.closePath();
                g.fill(body);
            }
            case HOME -> {
                Path2D house = new Path2D.Double();
                house.moveTo(12, 2.5);
                house.lineTo(21.5, 10.5);
                house.lineTo(20, 10.8);
                house.lineTo(20, 21);
                house.lineTo(14.5, 21);
                house.lineTo(14.5, 14.5);
                house.lineTo(9.5, 14.5);
                house.lineTo(9.5, 21);
                house.lineTo(4, 21);
                house.lineTo(4, 10.8);
                house.lineTo(2.5, 10.5);
                house.closePath();
                g.fill(house);
            }
            case GRID -> {
                for (int row = 0; row < 2; row++)
                    for (int col = 0; col < 2; col++)
                        g.fill(new RoundRectangle2D.Double(3 + col * 10, 3 + row * 10, 8, 8, 3, 3));
            }
            case GEAR -> {
                Area gear = new Area(new Ellipse2D.Double(5, 5, 14, 14));
                for (int i = 0; i < 8; i++) {
                    Area tooth = new Area(new RoundRectangle2D.Double(10, 1.5, 4, 6, 2, 2));
                    tooth.transform(java.awt.geom.AffineTransform.getRotateInstance(i * Math.PI / 4, 12, 12));
                    gear.add(tooth);
                }
                gear.subtract(new Area(new Ellipse2D.Double(8.8, 8.8, 6.4, 6.4)));
                g.fill(gear);
            }
            case CONSOLE -> {
                g.draw(new RoundRectangle2D.Double(3, 4, 18, 16, 4, 4));
                g.draw(new Line2D.Double(7, 9, 10, 12));
                g.draw(new Line2D.Double(10, 12, 7, 15));
                g.draw(new Line2D.Double(13, 15, 17, 15));
            }
            case CLOUD -> {
                Path2D cloud = new Path2D.Double();
                cloud.moveTo(8, 17);
                cloud.lineTo(6.5, 17);
                cloud.curveTo(1, 16.5, 2, 9, 7, 9.5);
                cloud.curveTo(8, 3, 17, 3.5, 17, 10);
                cloud.curveTo(23, 9.5, 23, 17, 17.5, 17);
                cloud.lineTo(16, 17);
                g.draw(cloud);
                g.draw(new Line2D.Double(12, 12, 12, 21));
                g.draw(new Line2D.Double(9, 18, 12, 21));
                g.draw(new Line2D.Double(15, 18, 12, 21));
            }
            case FOLDER -> {
                Path2D folder = new Path2D.Double();
                folder.moveTo(3, 6);
                folder.lineTo(9, 6);
                folder.lineTo(11.5, 8.5);
                folder.lineTo(21, 8.5);
                folder.lineTo(21, 19);
                folder.lineTo(3, 19);
                folder.closePath();
                g.fill(folder);
                g.draw(folder);
            }
            case PLAY -> {
                Path2D play = new Path2D.Double();
                play.moveTo(8, 5.5);
                play.lineTo(18.5, 12);
                play.lineTo(8, 18.5);
                play.closePath();
                g.fill(play);
                g.draw(play);
            }
            case STOP -> g.fill(new RoundRectangle2D.Double(6, 6, 12, 12, 3, 3));
            case BACK -> {
                g.draw(new Line2D.Double(5, 12, 19, 12));
                g.draw(new Line2D.Double(5, 12, 11, 6));
                g.draw(new Line2D.Double(5, 12, 11, 18));
            }
            case LIST -> {
                for (int row = 0; row < 3; row++) {
                    g.fill(new Ellipse2D.Double(3, 4.5 + row * 6, 3, 3));
                    g.draw(new Line2D.Double(10, 6 + row * 6, 20, 6 + row * 6));
                }
            }
            case MINIMIZE -> g.draw(new Line2D.Double(5, 12, 19, 12));
            case CLOSE -> {
                g.draw(new Line2D.Double(6, 6, 18, 18));
                g.draw(new Line2D.Double(18, 6, 6, 18));
            }
            case GLOBE -> {
                g.draw(new Ellipse2D.Double(3, 3, 18, 18));
                g.draw(new Ellipse2D.Double(8, 3, 8, 18));
                g.draw(new Line2D.Double(3, 12, 21, 12));
            }
            case PLUS -> {
                g.draw(new Line2D.Double(12, 5, 12, 19));
                g.draw(new Line2D.Double(5, 12, 19, 12));
            }
            case MORE -> {
                for (int i = 0; i < 3; i++) g.fill(new Ellipse2D.Double(3.5 + i * 7, 10.3, 3.4, 3.4));
            }
            case CHECK -> {
                g.draw(new Line2D.Double(5, 12.5, 10, 17.5));
                g.draw(new Line2D.Double(10, 17.5, 19, 7));
            }
            case CHEVRON -> {
                g.draw(new Line2D.Double(6, 9.5, 12, 15.5));
                g.draw(new Line2D.Double(12, 15.5, 18, 9.5));
            }
            case TRASH -> {
                g.draw(new Line2D.Double(4, 7, 20, 7));
                g.draw(new Line2D.Double(9, 4, 15, 4));
                g.draw(new RoundRectangle2D.Double(6, 7, 12, 14, 3, 3));
            }
        }
        g.dispose();
    }
}
