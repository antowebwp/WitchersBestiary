# Run only in a disposable default Superflat overworld, near 122 -60 106.
execute unless dimension minecraft:overworld run return fail
execute unless function witchersbestiary:qe04b/check_site run return fail
execute unless loaded 100 -60 98 run return fail
execute unless loaded 120 -60 103 run return fail
execute unless loaded 147 -60 104 run return fail
execute unless block 102 -61 98 minecraft:grass_block run return fail
execute unless block 124 -61 103 minecraft:grass_block run return fail
execute unless block 141 -61 101 minecraft:grass_block run return fail
execute unless block 100 -60 98 minecraft:air run return fail
execute unless block 110 -60 100 minecraft:air run return fail
execute unless block 139 -60 103 minecraft:air run return fail
execute if entity @e[type=witchersbestiary:story_npc,tag=wb_mill_borislav] run return fail
execute if entity @e[type=witchersbestiary:story_npc,tag=wb_mill_edmund] run return fail
execute if entity @e[type=witchersbestiary:story_npc,tag=wb_mill_ratibor] run return fail

# Village lane, notice bell and hunter's awning.
fill 100 -61 101 145 -61 105 minecraft:coarse_dirt replace minecraft:grass_block
fill 100 -61 98 108 -61 100 minecraft:cobblestone replace minecraft:grass_block
setblock 100 -60 98 minecraft:bell[facing=south,attachment=floor]
fill 106 -60 97 106 -58 97 minecraft:stripped_spruce_log
fill 109 -60 97 109 -58 97 minecraft:stripped_spruce_log
fill 106 -57 97 109 -57 99 minecraft:spruce_slab[type=top]
setblock 110 -60 100 minecraft:chiseled_bookshelf[facing=south]
setblock 114 -61 101 minecraft:coarse_dirt
setblock 119 -61 103 minecraft:gravel
setblock 119 -61 104 minecraft:gravel

# Mill courtyard and cabin, door facing the road.
fill 135 -61 96 145 -61 103 minecraft:stone_bricks
fill 135 -60 96 145 -56 96 minecraft:spruce_planks
fill 135 -60 97 135 -56 103 minecraft:spruce_planks
fill 145 -60 97 145 -56 103 minecraft:spruce_planks
fill 136 -60 103 144 -56 103 minecraft:spruce_planks
fill 134 -55 95 146 -55 104 minecraft:dark_oak_slab[type=top]
fill 138 -57 101 142 -57 101 minecraft:stripped_dark_oak_log[axis=x]
setblock 138 -58 101 minecraft:lantern[hanging=true]
setblock 141 -58 101 minecraft:lantern[hanging=true]
setblock 139 -60 103 minecraft:spruce_door[facing=south,half=lower]
setblock 139 -59 103 minecraft:spruce_door[facing=south,half=upper]
setblock 141 -60 101 minecraft:chiseled_stone_bricks

# Waterwheel and stone-lined ditch.
fill 146 -62 96 147 -62 104 minecraft:stone_bricks
fill 146 -61 96 147 -61 104 minecraft:water
fill 146 -59 100 149 -59 100 minecraft:stripped_dark_oak_log[axis=x]
fill 148 -61 100 148 -57 100 minecraft:dark_oak_planks
fill 148 -59 98 148 -59 102 minecraft:dark_oak_planks
setblock 148 -60 99 minecraft:dark_oak_planks
setblock 148 -58 99 minecraft:dark_oak_planks
setblock 148 -60 101 minecraft:dark_oak_planks
setblock 148 -58 101 minecraft:dark_oak_planks

execute positioned 102.5 -60 98.5 rotated 0 0 run wbnpc spawn witchersbestiary:mill_borislav
execute positioned 107.5 -60 98.5 rotated 0 0 run wbnpc spawn witchersbestiary:mill_edmund
execute positioned 132.5 -60 103.5 rotated 0 0 run wbnpc spawn witchersbestiary:mill_ratibor
# Keep actors at the marked stations in this fixed test scene.
data merge entity @e[type=witchersbestiary:story_npc,tag=wb_mill_borislav,limit=1] {NoAI:1b}
data merge entity @e[type=witchersbestiary:story_npc,tag=wb_mill_edmund,limit=1] {NoAI:1b}
data merge entity @e[type=witchersbestiary:story_npc,tag=wb_mill_ratibor,limit=1] {NoAI:1b}
