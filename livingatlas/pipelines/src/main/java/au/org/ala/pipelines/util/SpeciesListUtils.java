package au.org.ala.pipelines.util;

import au.org.ala.kvs.ALAPipelinesConfig;
import au.org.ala.kvs.ALAPipelinesConfigFactory;
import au.org.ala.kvs.ConservationListConfig;
import com.google.common.base.Strings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.gbif.pipelines.common.beam.options.InterpretationPipelineOptions;
import org.gbif.pipelines.core.pojo.HdfsConfigs;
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
      boolean includeInvasiveStatus) {
    return createTaxonProfileBuilder(
        speciesLists, includeConservationStatus, includeInvasiveStatus, Collections.emptySet());
  }

  /**
   * As above, and also keeps the statuses of the configured conservation lists, whether or not they
   * are flagged as threatened.
   */
  public static TaxonProfile.Builder createTaxonProfileBuilder(
      Iterable<SpeciesListRecord> speciesLists,
      boolean includeConservationStatus,
      boolean includeInvasiveStatus,
      Set<String> conservationListIds) {

    Iterator<SpeciesListRecord> iter = speciesLists.iterator();

    // a list can give a taxon several records (one per status), list its id once
    Set<String> speciesListIDs = new LinkedHashSet<>();
    List<ConservationStatus> conservationStatusList = new ArrayList<>();
    List<InvasiveStatus> invasiveStatusList = new ArrayList<>();

    while (iter.hasNext()) {

      SpeciesListRecord speciesListRecord = iter.next();
      speciesListIDs.add(speciesListRecord.getSpeciesListID());

      if (includeConservationStatus
          && (speciesListRecord.getIsThreatened()
              || conservationListIds.contains(speciesListRecord.getSpeciesListID()))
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

    // output a link to each occurrence record we've matched by taxonID
    TaxonProfile.Builder builder = TaxonProfile.newBuilder();
    builder.setSpeciesListID(new ArrayList<>(speciesListIDs));
    builder.setConservationStatuses(conservationStatusList);
    builder.setInvasiveStatuses(invasiveStatusList);
    return builder;
  }

  /** The ids of the lists configured under conservationLists in the pipelines config. */
  public static Set<String> conservationListIds(InterpretationPipelineOptions options) {
    return new HashSet<>(conservationSolrFieldByListId(options).keySet());
  }

  /** Configured conservation list id -> the Solr field its statuses are indexed into. */
  public static Map<String, String> conservationSolrFieldByListId(
      InterpretationPipelineOptions options) {
    ALAPipelinesConfig config =
        ALAPipelinesConfigFactory.getInstance(
                HdfsConfigs.create(options.getHdfsSiteConfig(), options.getCoreSiteConfig()),
                options.getProperties())
            .get();
    return ConservationListConfig.solrFieldByListId(config.getConservationLists());
  }
}
