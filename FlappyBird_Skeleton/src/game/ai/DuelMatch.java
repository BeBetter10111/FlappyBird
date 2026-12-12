package game.ai;

import game.core.AssetLoader;
import game.core.GameEpisode;

final class DuelMatch {
    enum Result { PLAYER, AI, DRAW }

    private final GameEpisode player;
    private final GameEpisode opponent;
    private final NeatPolicy policy;
    private final int maxTicks;

    DuelMatch(AssetLoader assets, NeatPolicy policy, int maxTicks) {
        player = new GameEpisode(assets);
        opponent = new GameEpisode(assets);
        this.policy = policy;
        this.maxTicks = maxTicks;
    }

    void reset(long seed) {
        player.reset(seed, GameEpisode.Mode.FULL);
        opponent.reset(seed, GameEpisode.Mode.FULL);
    }

    void step(boolean playerFlap) {
        if (!finished(player)) {
            player.step(playerFlap);
        }
        if (!finished(opponent)) {
            opponent.step(policy.flap(opponent.observe()));
        }
    }

    boolean finished(GameEpisode episode) {
        return episode.isDone() || episode.ticks() >= maxTicks;
    }

    boolean finished() {
        return finished(player) && finished(opponent);
    }

    Result result() {
        int scores = Integer.compare(player.score().getScore(), opponent.score().getScore());
        int difference = scores != 0 ? scores : Integer.compare(player.ticks(), opponent.ticks());
        if (difference == 0) {
            return Result.DRAW;
        }
        return difference > 0 ? Result.PLAYER : Result.AI;
    }

    GameEpisode player() { return player; }
    GameEpisode opponent() { return opponent; }
}
