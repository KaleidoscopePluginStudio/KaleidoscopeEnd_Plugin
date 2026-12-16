package ict.minesunshineone.end.effect;

public final class EndEffectRules {
    private EndEffectRules() { }
    public static double dreamLookVelocity(double velocityY, double lookY) { return dreamLookVelocity(velocityY, lookY, .06); }
    public static double dreamLookVelocity(double velocityY, double lookY, double factor) {
        return velocityY + (lookY - velocityY) * factor;
    }
    public record PreDamage(double reduced, double absorbed) { }
    public static PreDamage mint(double reduced, double absorption) { return mint(reduced, absorption, .2f); }
    public static PreDamage mint(double reduced, double absorption, float multiplier) {
        // NeoForge's pre-damage container stores both its input and the multiplication as float.
        // Round before allocating absorption; rounding only the final health damage can leak damage.
        float result = (float) reduced * multiplier;
        return new PreDamage(result, Math.min(absorption, Math.max(0, result)));
    }
}
