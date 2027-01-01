// The building the player is in, opened from above, and the one they have just left. BuildingCutawayGlobals.cs sets it.

// Where each building stands, a texel for each metre: the first in the upper half, the second in the lower.
global uniform sampler2D cutaway_footprints : filter_linear, repeat_disable;
// What stands higher than x in the first building dissolves, and is gone y metres further up. z and w: the second.
global uniform vec4 cutaway_cuts;
// For each building: xy where its half of the texture begins in the world, z where the walls of the player's storey
// end, w how far it is open, 0 to 1.
global uniform vec4 cutaway_room_0;
global uniform vec4 cutaway_room_1;

const float CUTAWAY_CELLS = 128.0;

vec4 cutaway_room(int building) {
	return building == 0 ? cutaway_room_0 : cutaway_room_1;
}

// 1 where the building stands, with a soft edge half a metre to either side of its walls.
float cutaway_ground(int building, vec2 at) {
	vec2 cell = at - cutaway_room(building).xy;
	if (any(lessThan(cell, vec2(0.0))) || any(greaterThanEqual(cell, vec2(CUTAWAY_CELLS)))) {
		return 0.0;
	}
	return textureLod(cutaway_footprints, vec2(cell.x, cell.y + float(building) * CUTAWAY_CELLS)
		/ vec2(CUTAWAY_CELLS, 2.0 * CUTAWAY_CELLS), 0.0).r;
}

// Whether each of the two buildings stands at the middle of a cell.
vec2 cutaway_buildings_at(vec2 cell_middle) {
	return step(0.5, vec2(cutaway_ground(0, cell_middle), cutaway_ground(1, cell_middle)));
}

// How much is gone of something that high in those buildings: 0 none of it, 1 all.
float cutaway_gone(vec2 buildings, float height) {
	vec2 over = clamp((vec2(height) - cutaway_cuts.xz) / max(cutaway_cuts.yw, vec2(0.001)), 0.0, 1.0);
	return max(buildings.x * over.x, buildings.y * over.y);
}

// How much of something in the air is hidden for the open room: 1 where it is in the room, or where the room is what
// one sees behind it.
float cutaway_indoors(vec3 at, vec3 eye) {
	float indoors = 0.0;
	for (int building = 0; building < 2; building++) {
		vec4 room = cutaway_room(building);
		if (room.w <= 0.0) {
			continue;
		}
		float hidden = at.y < room.z ? cutaway_ground(building, at.xz) : 0.0;
		// A line of sight that comes down between the tops of the walls ends in the room.
		vec3 sight = at - eye;
		if (sight.y < -0.001 && eye.y > room.z) {
			hidden = max(hidden, cutaway_ground(building, eye.xz + sight.xz * (room.z - eye.y) / sight.y));
		}
		indoors = max(indoors, room.w * smoothstep(0.35, 0.65, hidden));
	}
	return indoors;
}
