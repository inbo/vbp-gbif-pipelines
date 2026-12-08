package au.org.ala.specieslists;

import au.com.bytecode.opencsv.CSVReader;
import au.org.ala.kvs.ALAPipelinesConfig;
import au.org.ala.kvs.ALAPipelinesConfigFactory;
import au.org.ala.kvs.ConservationListConfig;
import au.org.ala.kvs.client.retrofit.SyncCall;
import au.org.ala.pipelines.options.SpeciesLevelPipelineOptions;
import au.org.ala.pipelines.util.VersionInfo;
import au.org.ala.pipelines.vocabulary.StateProvinceParser;
import au.org.ala.utils.CombinedYamlConfiguration;
import au.org.ala.utils.WsUtils;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import okhttp3.ResponseBody;
import org.apache.avro.file.DataFileWriter;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.hadoop.fs.FileStatus;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.gbif.api.vocabulary.Country;
import org.gbif.common.parsers.CountryParser;
import org.gbif.common.parsers.core.ParseResult;
import org.gbif.pipelines.common.beam.options.PipelinesOptionsFactory;
import org.gbif.pipelines.core.pojo.HdfsConfigs;
import org.gbif.pipelines.core.utils.FsUtils;
import org.gbif.pipelines.io.avro.SpeciesListRecord;
import org.slf4j.MDC;
import retrofit2.Call;

/**
 * This class downloads details of species lists marked as "Authoritative" from a species list tool
 * instance (see https://github.com/AtlasOfLivingAustralia/specieslist-webapp) and generates an AVRO
 * file dump with the @{@link SpeciesListRecord}.
 *
 * <p>Includes support for a flag to avoid downloading and regenerating the AVRO export if the last
 * modified date is within a time frame (default 1 day).
 *
 * @see {@link SpeciesListRecord}
 */
@Slf4j
public class SpeciesListDownloader {

  public static void main(String[] args) throws Exception {
    MDC.put("step", "SPECIES_LIST_DOWNLOAD");
    VersionInfo.print();
    String[] combinedArgs = new CombinedYamlConfiguration(args).toArgs("general", "speciesLists");
    SpeciesLevelPipelineOptions options =
        PipelinesOptionsFactory.create(SpeciesLevelPipelineOptions.class, combinedArgs);
    PipelinesOptionsFactory.registerHdfs(options);
    run(options);
  }

  public static void run(SpeciesLevelPipelineOptions options) throws IOException {

    // read config
    HdfsConfigs hdfsConfigs =
        HdfsConfigs.create(options.getHdfsSiteConfig(), options.getCoreSiteConfig());
    ALAPipelinesConfig config =
        ALAPipelinesConfigFactory.getInstance(hdfsConfigs, options.getProperties()).get();

    final StateProvinceParser stateProvinceParser =
        StateProvinceParser.getInstance(config.getLocationInfoConfig().getStateProvinceNamesFile());

    // get filesystem
    FileSystem fs = FsUtils.getFileSystem(hdfsConfigs, options.getInputPath());

    String outputPath = options.getSpeciesAggregatesPath() + options.getSpeciesListCachePath();

    // check timestamp
    log.info("Checking output path {}", outputPath);
    Path outputPathFs = new Path(outputPath);
    if (fs.exists(outputPathFs)) {
      FileStatus fileStatus = fs.getFileStatus(new Path(outputPath));
      long modificationTime = fileStatus.getModificationTime();
      long maxAgeInMillis = System.currentTimeMillis();
      long ageInMinutes = (maxAgeInMillis - modificationTime) / 60000;
      log.info(
          "Age: {} hrs {} mins (or {} minutes)",
          ageInMinutes / 60,
          ageInMinutes % 60,
          ageInMinutes);
      if (ageInMinutes < options.getMaxDownloadAgeInMinutes()) {
        log.info(
            "The age of the download is less than the max age {}. Will skip download.",
            options.getMaxDownloadAgeInMinutes());
        return;
      }
    }

    // Load species list service
    SpeciesListService service =
        WsUtils.createClient(config.getSpeciesListService(), SpeciesListService.class);

    // get authoritative list of lists
    Call<ListSearchResponse> call = service.getAuthoritativeLists();
    ListSearchResponse listsResponse = SyncCall.syncCall(call);
    List<SpeciesList> lists = new ArrayList<>(listsResponse.getLists());

    // lists configured for a conservation_<field> Solr field are used even if not authoritative
    Map<String, ConservationListConfig> conservationLists = new HashMap<>();
    ConservationListConfig.solrFieldByListId(config.getConservationLists()); // validates
    for (ConservationListConfig c : config.getConservationLists()) {
      conservationLists.put(c.getListId().trim(), c);
    }
    Set<String> listIds =
        lists.stream().map(SpeciesList::getDataResourceUid).collect(Collectors.toSet());
    for (String listId : conservationLists.keySet()) {
      if (!listIds.contains(listId)) {
        log.info("Conservation list {} is not authoritative, fetching it explicitly", listId);
        lists.add(SyncCall.syncCall(service.getList(listId)));
      }
    }

    // download individual lists
    log.info("Number of species lists {}", lists.size());

    log.info("Writing output to {}", outputPath);

    // create the output file

    try (OutputStream output = fs.create(new Path(outputPath));
        DataFileWriter<SpeciesListRecord> dataFileWriter =
            new DataFileWriter<>(new GenericDatumWriter<>(SpeciesListRecord.getClassSchema()))) {
      dataFileWriter.create(SpeciesListRecord.getClassSchema(), output);

      int counter = 0;
      for (SpeciesList list : lists) {

        counter++;
        log.info(
            "Downloading list {} of {} - {} -  {}",
            counter,
            lists.size(),
            list.getDataResourceUid(),
            list.getListName());
        ResponseBody responseBody =
            SyncCall.syncCall(service.downloadList(list.getDataResourceUid()));

        // File source, String encoding, String delimiter, Character quotes, Integer headerRows
        try (CSVReader csvReader =
            new CSVReader(new InputStreamReader(responseBody.byteStream(), "UTF-8"), ',', '"', 0)) {

          List<String> columnHeaders = Arrays.asList(csvReader.readNext());
          int guidIdx = columnHeaders.indexOf("guid");

          String region = null;

          if (list.getRegion() != null) {
            // match states
            ParseResult<String> match = stateProvinceParser.parse(list.getRegion());

            if (match.isSuccessful()) {
              region = match.getPayload();
            } else {
              // match country
              ParseResult<Country> pr = CountryParser.getInstance().parse(list.getRegion());
              if (pr.isSuccessful()) {
                region = pr.getPayload().name();
              } else {
                region = list.getRegion();
              }
            }
          }

          if (guidIdx > 0) {
            ConservationListConfig conservationList =
                conservationLists.get(list.getDataResourceUid());
            // a configured list uses its own columns; other lists keep the defaults
            String yearColumn =
                conservationList != null ? conservationList.getYearColumn() : DEFAULT_YEAR_COLUMN;
            String statusColumn =
                conservationList != null
                    ? conservationList.statusColumnOrDefault()
                    : ConservationListConfig.DEFAULT_STATUS_COLUMN;
            if (conservationList != null && !columnHeaders.contains(statusColumn)) {
              log.warn(
                  "Conservation list {} has no {} column, no statuses will be indexed",
                  list.getDataResourceUid(),
                  statusColumn);
            }
            if (conservationList != null
                && yearColumn != null
                && !columnHeaders.contains(yearColumn)) {
              log.warn(
                  "Conservation list {} has no {} column, all statuses will be kept",
                  list.getDataResourceUid(),
                  yearColumn);
            }
            Collection<SpeciesListRecord> records =
                readLatestRecords(csvReader, columnHeaders, list, region, yearColumn, statusColumn);
            for (SpeciesListRecord speciesListRecord : records) {
              dataFileWriter.append(speciesListRecord);
            }
            log.info("List {} gives {} taxon statuses", list.getDataResourceUid(), records.size());
          } else {
            log.warn(
                "List {} - {} does not supply a GUID column - hence this list will not be used",
                list.getDataResourceUid(),
                list.getListName());
          }
        }
      }
    }
    log.info("Finished. Output written to {}", outputPath);
  }

  /** The year column used for lists that are not configured as conservation lists. */
  static final String DEFAULT_YEAR_COLUMN = "eventDate";

  /**
   * Reads the item rows of one list (the header has already been read) and returns its records. A
   * list can hold several rows for the same taxon: one per assessment year, or several names
   * matched to the same taxon. Only the rows of the most recent year in yearColumn are kept (rows
   * without a year lose to rows with one); of those, every distinct status is kept, so a taxon can
   * get more than one record. Downstream steps group records by taxon without a defined order, so
   * the choice of year has to be made here.
   *
   * @param yearColumn the column with the assessment year, or null to keep every status
   * @param statusColumn the column with the status
   */
  static Collection<SpeciesListRecord> readLatestRecords(
      CSVReader csvReader,
      List<String> columnHeaders,
      SpeciesList list,
      String region,
      String yearColumn,
      String statusColumn)
      throws IOException {

    int guidIdx = columnHeaders.indexOf("guid");
    int statusIdx = columnHeaders.indexOf(statusColumn);
    int sourceStatusIdx = columnHeaders.indexOf("sourceStatus");
    int yearIdx = yearColumn != null ? columnHeaders.indexOf(yearColumn) : -1;

    // taxon -> (status|sourceStatus -> record), for the rows of the kept year only
    Map<String, Map<String, SpeciesListRecord>> recordsByTaxon = new LinkedHashMap<>();
    Map<String, Integer> yearByTaxon = new HashMap<>();
    int rowsRead = 0;

    String[] currentLine = csvReader.readNext();
    while (currentLine != null && currentLine.length == columnHeaders.size()) {
      String taxonID = currentLine[guidIdx];

      if (taxonID.length() > 0) {
        rowsRead++;
        int year = yearIdx >= 0 ? parseYear(currentLine[yearIdx]) : -1;
        Integer keptYear = yearByTaxon.get(taxonID);

        if (keptYear == null || year > keptYear) {
          recordsByTaxon.put(taxonID, new LinkedHashMap<>());
          yearByTaxon.put(taxonID, year);
        }
        if (keptYear == null || year >= keptYear) {
          String status = statusIdx >= 0 ? currentLine[statusIdx] : null;
          String sourceStatus = sourceStatusIdx >= 0 ? currentLine[sourceStatusIdx] : null;

          recordsByTaxon
              .get(taxonID)
              .putIfAbsent(
                  status + "|" + sourceStatus,
                  SpeciesListRecord.newBuilder()
                      .setTaxonID(taxonID)
                      .setSpeciesListID(list.getDataResourceUid())
                      .setStatus(status)
                      .setRegion(region)
                      .setIsInvasive(list.isInvasive())
                      .setIsThreatened(list.isThreatened())
                      .setSourceStatus(sourceStatus)
                      .build());
        }
      }
      currentLine = csvReader.readNext();
    }

    List<SpeciesListRecord> records = new ArrayList<>();
    recordsByTaxon.values().forEach(r -> records.addAll(r.values()));

    if (rowsRead > records.size()) {
      log.info(
          "List {} has {} rows for {} taxa; kept {} distinct statuses (year column: {})",
          list.getDataResourceUid(),
          rowsRead,
          recordsByTaxon.size(),
          records.size(),
          yearIdx >= 0 ? yearColumn : "none");
    }
    return records;
  }

  /** The leading 4-digit year of a date such as 2016, 2016-05 or 2016-05-01, or -1 if none. */
  static int parseYear(String date) {
    if (date == null) {
      return -1;
    }
    Matcher m = LEADING_YEAR.matcher(date);
    return m.find() ? Integer.parseInt(m.group(1)) : -1;
  }

  private static final Pattern LEADING_YEAR = Pattern.compile("^\\s*(\\d{4})");
}
