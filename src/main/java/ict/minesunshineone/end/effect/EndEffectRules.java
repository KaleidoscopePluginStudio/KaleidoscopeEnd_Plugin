package ict.minesunshineone.end.effect;

public final class EndEffectRules {
    private EndEffectRules() { }
    public static double dreamLookVelocity(double velocityY, double lookY) { return velocityY + (lookY - velocityY) * .06; }
    public record PreDamage(double reduced, double absorbed) { }
    public static PreDamage mint(double reduced, double absorption) {
        // NeoForge's pre-damage container stores both its input and the multiplication as float.
        // Round before allocating absorption; rounding only the final health damage can leak damage.
        float result = (float) reduced * .2f;
        return new PreDamage(result, Math.min(absorption, Math.max(0, result)));
    }
}
