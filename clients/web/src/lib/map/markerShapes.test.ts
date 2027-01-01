import { describe, expect, it } from "vitest";
import type { MapMarker } from "#lib/api/model.ts";
import { latLngsOf, markerName, markersToDraw } from "./markerShapes";

const marker = (id: string, style: string): MapMarker => ({
  id,
  style,
  label: undefined,
  east: 0,
  north: 0,
  radius: 10,
  points: undefined,
});

describe("markersToDraw", () => {
  it("draws a marker once, however many tiles it came with", () => {
    const zone = marker("war-zone:1", "WAR_ZONE");
    expect(markersToDraw([[zone], [zone]])).toEqual([zone]);
  });

  it("draws broad shapes first, so a war zone lies on top of a province", () => {
    const ids = markersToDraw([
      [marker("war-zone:1", "WAR_ZONE"), marker("province:1", "PROVINCE")],
    ]).map((m) => m.id);
    expect(ids).toEqual(["province:1", "war-zone:1"]);
  });
});

describe("markerName", () => {
  it("tells a province from the capital it is named after", () => {
    expect(markerName({ ...marker("province:1-0", "PROVINCE"), label: "Ulangol" })).toBe("Province of Ulangol");
    expect(markerName({ ...marker("town:1", "SETTLEMENT"), label: "Ulangol" })).toBe("Ulangol");
  });

  it("falls back to what the marker marks", () => {
    expect(markerName(marker("war-zone:1", "WAR_ZONE"))).toBe("War zone");
  });
});

describe("latLngsOf", () => {
  it("turns east, north pairs into Leaflet latitude, longitude", () => {
    expect(latLngsOf([10, 20, 30, 40])).toEqual([
      [20, 10],
      [40, 30],
    ]);
  });
});
