package com.witchersbestiary.combat;
/** Server-owned spawn snapshot; natural monsters continue using the existing live world phase. */
public interface ProgressiveEntityAccess {
 /** True once existing health was read or the entity has already joined a world. */
 boolean witcher$progressiveHasHealth();
 void witcher$progressiveMarkLoaded();
 long witcher$progressivePhase();
 void witcher$progressivePhase(long phase);
}
