package au.org.ala.kvs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConservationListConfigTest {

  @Test
  void givenYaml_thenListsParsedIntoPipelinesConfig() throws Exception {
    String yaml =
        "speciesListService:\n"
            + "  wsUrl: https://lists.example.org\n"
            + "conservationLists:\n"
            + "  - listId: dr552\n"
            + "    field: redlist_flanders\n"
            + "    yearColumn: eventDate\n"
            + "  - listId: dr574\n";

    ALAPipelinesConfig config =
        new ObjectMapper(new YAMLFactory()).readValue(yaml, ALAPipelinesConfig.class);

    assertEquals(2, config.getConservationLists().size());
    ConservationListConfig redList = config.getConservationLists().get(0);
    assertEquals("eventDate", redList.getYearColumn());
    assertEquals("status", redList.statusColumnOrDefault());
    assertNull(config.getConservationLists().get(1).getYearColumn());
    assertEquals(
        Map.of("dr552", "conservation_redlist_flanders", "dr574", "conservation_dr574"),
        ConservationListConfig.solrFieldByListId(config.getConservationLists()));
  }

  @Test
  void givenNoConservationLists_thenEmpty() throws Exception {
    ALAPipelinesConfig config =
        new ObjectMapper(new YAMLFactory())
            .readValue("speciesListService:\n  wsUrl: x\n", ALAPipelinesConfig.class);

    assertTrue(ConservationListConfig.solrFieldByListId(config.getConservationLists()).isEmpty());
  }

  @Test
  void solrField_givenOddCharacters_thenReplaced() {
    assertEquals(
        "conservation_red_list_2015",
        new ConservationListConfig("dr1", "red-list 2015", null, null).solrField());
  }

  @Test
  void solrFieldByListId_givenDuplicates_thenRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ConservationListConfig.solrFieldByListId(
                Arrays.asList(
                    new ConservationListConfig("dr1", "iucn", null, null),
                    new ConservationListConfig("dr2", "iucn", null, null))));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ConservationListConfig.solrFieldByListId(
                Arrays.asList(
                    new ConservationListConfig("dr1", "a", null, null),
                    new ConservationListConfig("dr1", "b", null, null))));
  }
}
