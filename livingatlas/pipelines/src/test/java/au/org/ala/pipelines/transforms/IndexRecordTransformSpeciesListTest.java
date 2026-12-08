package au.org.ala.pipelines.transforms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import au.org.ala.pipelines.util.SpeciesListUtils;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.gbif.pipelines.io.avro.IndexRecord;
import org.gbif.pipelines.io.avro.SpeciesListRecord;
import org.gbif.pipelines.io.avro.TaxonProfile;
import org.junit.jupiter.api.Test;

class IndexRecordTransformSpeciesListTest {

  private static final Map<String, String> CONSERVATION_FIELDS =
      Map.of("dr552", "conservation_redlist_flanders", "dr574", "conservation_iucn");

  private static IndexRecord.Builder newIndexRecord() {
    IndexRecord.Builder b = IndexRecord.newBuilder().setId("someId");
    b.setStrings(new HashMap<>());
    b.setMultiValues(new HashMap<>());
    return b;
  }

  private static SpeciesListRecord item(
      String listId, boolean threatened, String region, String status) {
    return SpeciesListRecord.newBuilder()
        .setTaxonID("AAAA")
        .setSpeciesListID(listId)
        .setIsThreatened(threatened)
        .setIsInvasive(false)
        .setRegion(region)
        .setStatus(status)
        .setSourceStatus(null)
        .build();
  }

  /** Builds the profile as the species list pipeline does, then indexes it. */
  private static IndexRecord.Builder index(SpeciesListRecord... items) {
    TaxonProfile tpr =
        SpeciesListUtils.createTaxonProfileBuilder(
                Arrays.asList(items), true, true, CONSERVATION_FIELDS.keySet())
            .setId("someId")
            .build();
    IndexRecord.Builder b = newIndexRecord();
    IndexRecordTransform.addConservationListStatuses(tpr, CONSERVATION_FIELDS, b);
    return b;
  }

  @Test
  void givenConfiguredLists_thenEachInItsOwnFieldWhateverFlagsAndRegion() {
    // neither list is flagged threatened, and their regions don't match anything
    IndexRecord.Builder b =
        index(
            item("dr552", false, "Vlaanderen", "Endangered (EN)"),
            item("dr574", false, "Global", "Least Concern (LC)"));

    assertEquals(
        Collections.singletonList("Endangered (EN)"),
        b.getMultiValues().get("conservation_redlist_flanders"));
    assertEquals(
        Collections.singletonList("Least Concern (LC)"),
        b.getMultiValues().get("conservation_iucn"));
  }

  @Test
  void givenSeveralStatusesFromOneList_thenAllIndexedOnce() {
    IndexRecord.Builder b =
        index(
            item("dr574", false, "Global", "Least Concern (LC)"),
            item("dr574", false, "Global", "Data Deficient (DD)"),
            item("dr574", false, "Global", "Least Concern (LC)"));

    assertEquals(
        Arrays.asList("Least Concern (LC)", "Data Deficient (DD)"),
        b.getMultiValues().get("conservation_iucn"));
  }

  @Test
  void givenListNotConfigured_thenNoConservationField() {
    IndexRecord.Builder b = index(item("dr559", true, "Vlaanderen", "Vulnerable (VU)"));

    assertTrue(b.getMultiValues().keySet().stream().noneMatch(k -> k.startsWith("conservation_")));
  }

  @Test
  void givenEmptyStatus_thenNotIndexed() {
    IndexRecord.Builder b = index(item("dr552", false, "Vlaanderen", ""));

    assertFalse(b.getMultiValues().containsKey("conservation_redlist_flanders"));
  }

  @Test
  void givenListWithSeveralRecordsForTaxon_thenListIdOnceInSpeciesListUid() {
    TaxonProfile tpr =
        SpeciesListUtils.createTaxonProfileBuilder(
                Arrays.asList(
                    item("dr574", false, "Global", "Least Concern (LC)"),
                    item("dr574", false, "Global", "Data Deficient (DD)")),
                true,
                true,
                Set.of("dr574"))
            .setId("someId")
            .build();

    assertEquals(Collections.singletonList("dr574"), tpr.getSpeciesListID());
  }
}
