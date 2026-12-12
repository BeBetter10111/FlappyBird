package game.entities;

import game.core.Collidable;
import game.rendering.Renderable;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;

public class Monster implements Renderable, Collidable {
    private final BufferedImage sprite;
    private final Pipe nextPipe;
    private final int offsetX;
    private final int y;
    private int hp;
    private boolean alive = true;

    Monster(BufferedImage sprite, Pipe nextPipe, int x, int y, int hp) {
        this.sprite = sprite;
        this.nextPipe = nextPipe;
        this.offsetX = x - nextPipe.getX();
        this.y = y;
        this.hp = hp;
    }

    @Override
    public void render(Graphics2D g) {
        if (alive) {
            g.drawImage(sprite, getX(), y, null);
        } else {
            g.setColor(java.awt.Color.RED);
            g.fillRect(getX(), y, sprite.getWidth(), sprite.getHeight());
        }
    }

    @Override
    public Rectangle getBounds() {
        if (alive) {
            return new Rectangle(getX(), y, sprite.getWidth(), sprite.getHeight());
        }
        return new Rectangle();
    }

    @Override
    public boolean collidesWith(Collidable other) {
        return getBounds().intersects(other.getBounds());
    }

    public void takeDamage(int damage) {
        hp -= damage;
        if (hp <= 0) {
            alive = false;
        }
    }

    public boolean isAlive() { return alive; }
    public boolean isOffScreen() { return getX() + sprite.getWidth() <= 0; }
    public int getHp() { return hp; }
    public int getX() { return nextPipe.getX() + offsetX; }
    public int getY() { return y; }
}
