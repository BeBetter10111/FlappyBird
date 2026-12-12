package game.ai;

import game.core.AssetLoader;
import game.core.DashController;
import game.core.GameEpisode;
import game.entities.Bird;
import game.entities.BulletManager;

final class DuelMatchTest {
    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        AssetLoader assets = new AssetLoader();
        checkTickBasedPowerUps(assets);
        NeatPolicy policy = NeatPolicy.parse("flappy-neat-v1 4\n0 0 1 -1 1");
        DuelMatch match = new DuelMatch(assets, policy, 120);
        GameEpisode simulation = new GameEpisode(assets);
        long seed = 42L;
        match.reset(seed);
        simulation.reset(seed, GameEpisode.Mode.FULL);
        while (!match.player().isDone()) {
            boolean flap = policy.flap(simulation.observe());
            simulation.step(flap);
            match.step(false);
            check(simulation.observe().equals(match.opponent().observe()),
                    "Seeded match and training simulation diverged");
        }

        int playerTicks = match.player().ticks();
        check(!match.finished(), "The match must continue after the player's collision");
        while (!match.finished()) {
            match.step(false);
        }
        check(match.player().ticks() == playerTicks, "The finished lane must stay frozen");
        check(match.opponent().ticks() == 120, "The surviving lane must reach the tick limit");
        check(match.result() == DuelMatch.Result.AI, "Survival time must break equal scores");
        match.step(true);
        check(match.opponent().ticks() == 120, "No lane may step after the tick limit");

        DuelMatch tied = new DuelMatch(assets, NeatPolicy.parse("flappy-neat-v1 4"), 120);
        tied.reset(seed);
        while (!tied.finished()) {
            tied.step(false);
        }
        check(tied.result() == DuelMatch.Result.DRAW, "Identical runs must draw");
    }

    private static void checkTickBasedPowerUps(AssetLoader assets) {
        Bird bird = new Bird(assets, new DashController());
        bird.setBulletManager(new BulletManager(assets));
        bird.collectBullet();
        bird.activateDash();
        for (int tick = 1; tick <= 230; tick++) {
            bird.update();
            int remaining = Math.max(0, 3 - tick / 60);
            check(bird.getBulletCount() == remaining, "Auto-fire must follow the simulation tick");
            check(bird.isDashing() == (tick < 230), "Dash phases must follow the simulation tick");
        }
        bird.reset();
        check(!bird.isDashing() && bird.getBulletCount() == 0, "A reset must clear both power-ups");
    }
}
