package com.uhims.service;

import com.uhims.model.Location;
import com.uhims.model.Recommendation;
import java.util.ArrayList;
import java.util.List;

public class RecommendationEngine {
  public List<Recommendation> forSite(Location location, String nearest) {
    List<Recommendation> recommendations = new ArrayList<>();
    if (location.vegetation() < 20)
      recommendations.add(
          new Recommendation(
              "Native canopy trees, pocket parks, and green corridors", "vegetation below 20%"));
    if (location.builtUp() > 55)
      recommendations.add(
          new Recommendation(
              "Green roofs, vertical gardens, reflective roofs, and passive ventilation",
              "built-up share above 55%"));
    if (location.roadCoverage() > 30)
      recommendations.add(
          new Recommendation(
              "Reflective pavement, shaded walkways, and permeable paving",
              "road coverage above 30%"));
    if (location.traffic() > 75)
      recommendations.add(
          new Recommendation(
              "BMTC/Metro feeder services, cycling lanes, and anti-idling zones",
              "traffic index above 75"));
    if (nearest != null)
      recommendations.add(
          new Recommendation(
              "Consider connections to monitored green reference site " + nearest,
              "straight-line spatial context only; not measured cooling reach"));
    return List.copyOf(recommendations);
  }
}
