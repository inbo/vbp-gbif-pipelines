package au.org.ala.pipelines.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.gbif.pipelines.io.avro.SpeciesListRecord;
import org.gbif.pipelines.io.avro.TaxonProfile;
import org.junit.jupiter.api.Test;

class SpeciesListUtilsTest {

  @Test
  void createTaxonProfileBuilder_includesConfiguredNonThreatenedListsInPriorityOrder() {
    TaxonProfile profile =
        SpeciesListUtils.createTaxonProfileBuilder(
                Arrays.asList(
                    speciesList("dr86", "NT", false),
                    speciesList("dr85", "LC", false),
                    speciesList("dr574", "LC", false)),
                true,
                false,
                "dr85, dr86")
            .setId("record-1")
            .build();

    List<String> selectedStatuses =
        profile.getConservationStatuses().stream()
            .map(status -> status.getSpeciesListID() + ":" + status.getStatus())
            .collect(Collectors.toList());

    assertEquals(Arrays.asList("dr85:LC", "dr86:NT"), selectedStatuses);
  }

  @Test
  void createTaxonProfileBuilder_ignoresUnconfiguredNonThreatenedLists() {
    TaxonProfile profile =
        SpeciesListUtils.createTaxonProfileBuilder(
                Arrays.asList(speciesList("dr574", "LC", false)), true, false, "")
            .setId("record-1")
            .build();

    assertEquals(0, profile.getConservationStatuses().size());
  }

  @Test
  void createTaxonProfileBuilder_usesOlderListWhenHigherPriorityListHasNoRecord() {
    TaxonProfile profile =
        SpeciesListUtils.createTaxonProfileBuilder(
                Arrays.asList(speciesList("dr85", "LC", false)),
                true,
                false,
                "dr85,dr86")
            .setId("record-1")
            .build();

    assertEquals("dr85", profile.getConservationStatuses().get(0).getSpeciesListID());
    assertEquals("LC", profile.getConservationStatuses().get(0).getStatus());
  }

  private SpeciesListRecord speciesList(String id, String status, boolean threatened) {
    return SpeciesListRecord.newBuilder()
        .setSpeciesListID(id)
        .setTaxonID("taxon-1")
        .setRegion("Flanders")
        .setStatus(status)
        .setSourceStatus(null)
        .setIsThreatened(threatened)
        .setIsInvasive(false)
        .build();
  }
}
