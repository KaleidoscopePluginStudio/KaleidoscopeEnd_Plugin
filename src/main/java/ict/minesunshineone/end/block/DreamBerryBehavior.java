package ict.minesunshineone.end.block;

import ict.minesunshineone.addons.block.FruitVineBehavior;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.util.Direction;

public final class DreamBerryBehavior extends FruitVineBehavior {
    public static final String HEAD="kaleidoscope_end:dream_berry_head",BODY="kaleidoscope_end:dream_berry_plant",FRUIT="kaleidoscope_end:dream_berry";
    public DreamBerryBehavior(BlockDefinition block,boolean head){super(block,head,new Profile(HEAD,BODY,FRUIT,Direction.DOWN,true));}
    public static DreamBerryBehavior from(ImmutableBlockState state){return state==null?null:state.behavior().getFirst(DreamBerryBehavior.class);}
}
