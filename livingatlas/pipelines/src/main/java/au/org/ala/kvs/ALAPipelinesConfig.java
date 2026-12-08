package au.org.ala.kvs;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import org.gbif.pipelines.core.config.model.PipelinesConfig;
import org.gbif.pipelines.core.config.model.SamplingConfig;
import org.gbif.pipelines.core.config.model.WsConfig;

/** Living Atlas configuration extensions */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ALAPipelinesConfig implements Serializable {

  PipelinesConfig gbifConfig;
  GeocodeShpConfig geocodeConfig;
  LocationInfoConfig locationInfoConfig;
  RecordedByConfig recordedByConfig;
  ALANameMatchConfig alaNameMatchConfig;

  // ALA specific
  public WsConfig collectory;
  public WsConfig alaNameMatch;
  public WsConfig sds;
  public String sensitivityVocabFile;
  public WsConfig speciesListService;
  public WsConfig imageService;
  public SamplingConfig samplingService;

  /** Species lists whose statuses are indexed into conservation_&lt;field&gt; Solr fields. */
  public List<ConservationListConfig> conservationLists;

  public ALAPipelinesConfig() {
    conservationLists = new ArrayList<>();
    gbifConfig = new PipelinesConfig();
    locationInfoConfig = new LocationInfoConfig();
    collectory = new WsConfig();
    alaNameMatch = new WsConfig();
    speciesListService = new WsConfig();
    imageService = new WsConfig();
    samplingService = new SamplingConfig();
  }
}
