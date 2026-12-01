package com.uhims.service;

import com.uhims.model.*;
import java.util.*;

public class RecommendationEngine {
  public List<Recommendation> forSite(Location l, String nearest) {
    List<Recommendation> r = new ArrayList<>();
    if (l.vegetation() < 20)
      r.add(
          new Recommendation(
              "Native canopy trees, pocket parks, and green corridors", "vegetation below 20%"));
    if (l.builtUp() > 55)
      r.add(
          new Recommendation(
              "Green roofs, vertical gardens, reflective roofs, and passive ventilation",
              "built-up share above 55%"));
    if (l.roadCoverage() > 30)
      r.add(
          new Recommendation(
              "Reflective pavement, shaded walkways, and permeable paving",
              "road coverage above 30%"));
    if (l.traffic() > 75)
      r.add(
          new Recommendation(
              "BMTC/Metro feeder services, cycling lanes, and anti-idling zones",
              "traffic index above 75"));
    if (nearest != null)
      r.add(
          new Recommendation(
              "Consider connections to monitored green reference site " + nearest,
              "straight-line spatial context only; not measured cooling reach"));
    return List.copyOf(r);
  }
}
