package au.org.ala.pipelines.util;

import com.google.common.base.Strings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.gbif.pipelines.io.avro.*;

/** Utility code for integration with species lists. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class SpeciesListUtils {

  /**
   * Creates a reusable template (Builder) for a TaxonProfile based on the supplied species lists.
   */
  public static TaxonProfile.Builder createTaxonProfileBuilder(
      Iterable<SpeciesListRecord> speciesLists,
      boolean includeConservationStatus,
      boolean includeInvasiveStatus,
      String conservationStatusListPriority) {

    Iterator<SpeciesListRecord> iter = speciesLists.iterator();

    List<String> speciesListIDs = new ArrayList<>();
    List<ConservationStatus> conservationStatusList = new ArrayList<>();
    List<InvasiveStatus> invasiveStatusList = new ArrayList<>();
    Map<String, Integer> conservationStatusListPriorities =
        parseConservationStatusListPriorities(conservationStatusListPriority);

    while (iter.hasNext()) {

      SpeciesListRecord speciesListRecord = iter.next();
      speciesListIDs.add(speciesListRecord.getSpeciesListID());

      if (includeConservationStatus
          && (speciesListRecord.getIsThreatened()
              || conservationStatusListPriorities.containsKey(speciesListRecord.getSpeciesListID()))
          && (!Strings.isNullOrEmpty(speciesListRecord.getSourceStatus())
              || !Strings.isNullOrEmpty(speciesListRecord.getStatus()))) {
        conservationStatusList.add(
            ConservationStatus.newBuilder()
                .setSpeciesListID(speciesListRecord.getSpeciesListID())
                .setRegion(speciesListRecord.getRegion())
                .setSourceStatus(speciesListRecord.getSourceStatus())
                .setStatus(speciesListRecord.getStatus())
                .build());
      } else if (includeInvasiveStatus && speciesListRecord.getIsInvasive()) {
        invasiveStatusList.add(
            InvasiveStatus.newBuilder()
                .setSpeciesListID(speciesListRecord.getSpeciesListID())
                .setRegion(speciesListRecord.getRegion())
                .build());
      }
    }

    conservationStatusList.sort(
        Comparator.comparingInt(
            status ->
                conservationStatusListPriorities.getOrDefault(status.getSpeciesListID(), -1)));

    // output a link to each occurrence record we've matched by taxonID
    TaxonProfile.Builder builder = TaxonProfile.newBuilder();
    builder.setSpeciesListID(speciesListIDs);
    builder.setConservationStatuses(conservationStatusList);
    builder.setInvasiveStatuses(invasiveStatusList);
    return builder;
  }

  public static Map<String, Integer> parseConservationStatusListPriorities(String listIds) {
    Map<String, Integer> priorities = new HashMap<>();
    if (Strings.isNullOrEmpty(listIds)) {
      return priorities;
    }

    int priority = 0;
    for (String listId : listIds.split(",")) {
      String trimmedListId = listId.trim();
      if (!trimmedListId.isEmpty() && !priorities.containsKey(trimmedListId)) {
        priorities.put(trimmedListId, priority++);
      }
    }
    return priorities;
  }
}
