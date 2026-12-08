package au.org.ala.specieslists;

import static org.junit.jupiter.api.Assertions.assertEquals;

import au.com.bytecode.opencsv.CSVReader;
import java.io.StringReader;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.gbif.pipelines.io.avro.SpeciesListRecord;
import org.junit.jupiter.api.Test;

class SpeciesListDownloaderTest {

  private static final SpeciesList LIST =
      SpeciesList.builder()
          .dataResourceUid("dr85")
          .listName("validated red lists flanders")
          .isThreatened(true)
          .build();

  /** taxon -> its kept statuses, sorted */
  private static Map<String, TreeSet<String>> statusesByTaxon(
      String csv, String yearColumn, String statusColumn) throws Exception {
    try (CSVReader reader = new CSVReader(new StringReader(csv), ',', '"', 0)) {
      List<String> headers = Arrays.asList(reader.readNext());
      Collection<SpeciesListRecord> records =
          SpeciesListDownloader.readLatestRecords(
              reader, headers, LIST, "BELGIUM", yearColumn, statusColumn);
      return records.stream()
          .collect(
              Collectors.groupingBy(
                  SpeciesListRecord::getTaxonID,
                  Collectors.mapping(
                      r -> "" + r.getStatus(), Collectors.toCollection(TreeSet::new))));
    }
  }

  private static TreeSet<String> set(String... values) {
    return new TreeSet<>(Arrays.asList(values));
  }

  @Test
  void readLatestRecords_givenTwoAssessmentYears_thenOnlyMostRecentStatusKept() throws Exception {
    // the newer row comes first, so this does not pass by keeping the last row
    String csv =
        "\"Supplied Name\",\"eventDate\",\"status\",\"guid\"\n"
            + "\"Species A\",\"2016\",\"Endangered (EN)\",\"3LXZ5\"\n"
            + "\"Species A\",\"2004\",\"Near Threatened (NT)\",\"3LXZ5\"\n"
            + "\"Species B\",\"2004\",\"Least Concern (LC)\",\"CVW3C\"\n"
            + "\"Species B\",\"2016-05-01\",\"Near Threatened (NT)\",\"CVW3C\"\n";

    Map<String, TreeSet<String>> statuses = statusesByTaxon(csv, "eventDate", "status");

    assertEquals(2, statuses.size());
    assertEquals(set("Endangered (EN)"), statuses.get("3LXZ5"));
    assertEquals(set("Near Threatened (NT)"), statuses.get("CVW3C"));
  }

  @Test
  void readLatestRecords_givenTwoNamesInSameYear_thenBothStatusesKept() throws Exception {
    // two supplied names matched to the same taxon, as in the IUCN list
    String csv =
        "\"Supplied Name\",\"yearPublished\",\"status\",\"guid\"\n"
            + "\"Arion distinctus\",\"2017\",\"Least Concern (LC)\",\"AAAA\"\n"
            + "\"Arion vejdowskyi\",\"2017\",\"Data Deficient (DD)\",\"AAAA\"\n"
            + "\"Arion distinctus\",\"2017\",\"Least Concern (LC)\",\"AAAA\"\n"
            + "\"Arion distinctus\",\"2010\",\"Vulnerable (VU)\",\"AAAA\"\n";

    assertEquals(
        set("Data Deficient (DD)", "Least Concern (LC)"),
        statusesByTaxon(csv, "yearPublished", "status").get("AAAA"));
  }

  @Test
  void readLatestRecords_givenRowWithoutYear_thenRowWithYearWins() throws Exception {
    String csv =
        "\"Supplied Name\",\"eventDate\",\"status\",\"guid\"\n"
            + "\"Species A\",\"2010\",\"Vulnerable (VU)\",\"AAAA\"\n"
            + "\"Species A\",\"\",\"Least Concern (LC)\",\"AAAA\"\n";

    assertEquals(set("Vulnerable (VU)"), statusesByTaxon(csv, "eventDate", "status").get("AAAA"));
  }

  @Test
  void readLatestRecords_givenNoYearColumn_thenAllDistinctStatusesKept() throws Exception {
    String csv =
        "\"Supplied Name\",\"status\",\"guid\"\n"
            + "\"Mustela putorius\",\"Wettelijk bepaald:  cat4\",\"AAAA\"\n"
            + "\"Mustela putorius\",\"Wettelijk bepaald:  cat1\",\"AAAA\"\n"
            + "\"Species B\",\"Wettelijk bepaald:  cat2\",\"BBBB\"\n";

    Map<String, TreeSet<String>> statuses = statusesByTaxon(csv, null, "status");

    assertEquals(set("Wettelijk bepaald:  cat1", "Wettelijk bepaald:  cat4"), statuses.get("AAAA"));
    assertEquals(set("Wettelijk bepaald:  cat2"), statuses.get("BBBB"));
  }

  @Test
  void readLatestRecords_givenOtherStatusColumn_thenThatColumnRead() throws Exception {
    String csv =
        "\"Supplied Name\",\"status\",\"RLC\",\"guid\"\n"
            + "\"Species A\",\"ignored\",\"Bedreigd\",\"AAAA\"\n";

    assertEquals(set("Bedreigd"), statusesByTaxon(csv, null, "RLC").get("AAAA"));
  }

  @Test
  void parseYear_givenVariousFormats_thenLeadingYear() {
    assertEquals(2016, SpeciesListDownloader.parseYear("2016"));
    assertEquals(2016, SpeciesListDownloader.parseYear("2016-05"));
    assertEquals(2016, SpeciesListDownloader.parseYear(" 2016-05-01T00:00:00Z"));
    assertEquals(-1, SpeciesListDownloader.parseYear(""));
    assertEquals(-1, SpeciesListDownloader.parseYear(null));
    assertEquals(-1, SpeciesListDownloader.parseYear("unknown"));
  }
}
