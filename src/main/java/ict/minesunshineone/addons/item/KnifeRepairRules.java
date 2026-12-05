package ict.minesunshineone.addons.item;

/** Vanilla material repair uses floor(maxDamage/4), including the fifth unit needed by some odd durability values. */
public final class KnifeRepairRules {
    private KnifeRepairRules(){}
    public record Repair(int damage,int materials,int levels,int priorWork){}
    public static Repair repair(int maximum,int damage,int materials,int leftPrior,int rightPrior,boolean rename){
        if(maximum<1||damage<0||damage>=maximum||materials<0||leftPrior<0||rightPrior<0)throw new IllegalArgumentException("Invalid anvil inputs");
        int unit=maximum/4;if(unit==0||damage==0||materials==0)return null;
        int used=(int)Math.min(materials,((long)damage+unit-1)/unit);int remaining=(int)Math.max(0,(long)damage-(long)unit*used);
        return new Repair(remaining,used,(int)Math.min(Integer.MAX_VALUE,(long)leftPrior+rightPrior+used+(rename?1:0)),
                (int)Math.min(Integer.MAX_VALUE,(long)Math.max(leftPrior,rightPrior)*2+1));
    }
}
