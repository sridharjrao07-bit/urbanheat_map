package com.uhims.service;

import com.uhims.model.HeatAnalysisResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Reports rank ranges when each heuristic priority weight changes independently by ±20%. */
public final class PrioritySensitivityService {
  public record RankRange(
      long locationId, String site, int baseRank, int bestRank, int worstRank) {}

  private record Ranked(HeatAnalysisResult site, double score) {}

  public List<RankRange> analyze(List<HeatAnalysisResult> results) {
    List<HeatAnalysisResult> eligible =
        results.stream()
            .filter(result -> !result.location().reference() && result.uhi() != null)
            .toList();
    if (eligible.isEmpty()) return List.of();

    Map<Long, Integer> baseRanks =
        ranks(eligible, result -> HeatCalculatorService.priority(result.uhi(), result.location()));
    Map<Long, Integer> best = new HashMap<>(baseRanks);
    Map<Long, Integer> worst = new HashMap<>(baseRanks);
    double[] base = weightsArray(HeatCalculatorService.priorityWeights());
    for (int component = 0; component < base.length; component++) {
      for (double change : new double[] {-0.20, 0.20}) {
        double[] variant = base.clone();
        variant[component] *= 1 + change;
        double total = 0;
        for (double weight : variant) total += weight;
        for (int index = 0; index < variant.length; index++) variant[index] /= total;
        HeatCalculatorService.PriorityWeights weights =
            new HeatCalculatorService.PriorityWeights(
                variant[0], variant[1], variant[2], variant[3], variant[4]);
        Map<Long, Integer> variantRanks =
            ranks(
                eligible,
                result -> HeatCalculatorService.priority(result.uhi(), result.location(), weights));
        variantRanks.forEach(
            (site, rank) -> {
              best.merge(site, rank, Math::min);
              worst.merge(site, rank, Math::max);
            });
      }
    }
    return eligible.stream()
        .map(
            result ->
                new RankRange(
                    result.location().id(),
                    result.location().name(),
                    baseRanks.get(result.location().id()),
                    best.get(result.location().id()),
                    worst.get(result.location().id())))
        .sorted(Comparator.comparingInt(RankRange::baseRank))
        .toList();
  }

  private Map<Long, Integer> ranks(
      List<HeatAnalysisResult> sites, Function<HeatAnalysisResult, Double> score) {
    List<Ranked> ranking = new ArrayList<>();
    sites.forEach(site -> ranking.add(new Ranked(site, score.apply(site))));
    ranking.sort(
        Comparator.comparingDouble(Ranked::score)
            .reversed()
            .thenComparing(value -> value.site().location().name())
            .thenComparingLong(value -> value.site().location().id()));
    Map<Long, Integer> ranks = new HashMap<>();
    for (int index = 0; index < ranking.size(); index++) {
      ranks.put(ranking.get(index).site().location().id(), index + 1);
    }
    return ranks;
  }

  private double[] weightsArray(HeatCalculatorService.PriorityWeights weights) {
    return new double[] {
      weights.uhi(), weights.vegetation(), weights.builtUp(), weights.road(), weights.traffic()
    };
  }
}
