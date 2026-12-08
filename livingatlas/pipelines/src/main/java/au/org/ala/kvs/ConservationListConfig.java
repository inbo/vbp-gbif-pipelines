package au.org.ala.kvs;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.io.Serializable;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A species list whose status column is indexed into its own multi-valued Solr field, {@code
 * conservation_<field>}. The list is used whatever its flags (authoritative, threatened) and
 * region: every record of a listed taxon gets the status.
 *
 * <pre>
 * conservationLists:
 *   - listId: dr552
 *     field: redlist_flanders
 *     yearColumn: eventDate
 * </pre>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ConservationListConfig implements Serializable {

  public static final String SOLR_FIELD_PREFIX = "conservation_";
  public static final String DEFAULT_STATUS_COLUMN = "status";

  /** The list's data resource uid, e.g. dr552. */
  String listId;

  /**
   * The Solr field suffix: the status is indexed as conservation_&lt;field&gt;. Optional, the list
   * id is used when empty. Use the same alias in every environment, so the portal config does not
   * depend on list ids.
   */
  String field;

  /**
   * Optional column holding the year of the assessment. When a taxon has rows with different years
   * only the rows of the most recent year are kept. Without it, all statuses are kept.
   */
  String yearColumn;

  /** Optional column holding the status, {@value #DEFAULT_STATUS_COLUMN} by default. */
  String statusColumn;

  /** The Solr field this list's statuses are indexed into. */
  public String solrField() {
    String suffix = field != null && !field.trim().isEmpty() ? field : listId;
    return SOLR_FIELD_PREFIX + suffix.trim().replaceAll("[^A-Za-z0-9_]", "_");
  }

  public String statusColumnOrDefault() {
    return statusColumn != null && !statusColumn.trim().isEmpty()
        ? statusColumn.trim()
        : DEFAULT_STATUS_COLUMN;
  }

  /**
   * Maps each configured list id to its Solr field.
   *
   * @throws IllegalArgumentException when a list has no id, or two entries share a list id or a
   *     Solr field
   */
  public static Map<String, String> solrFieldByListId(List<ConservationListConfig> lists) {
    if (lists == null || lists.isEmpty()) {
      return Collections.emptyMap();
    }
    Map<String, String> fieldByListId = new HashMap<>();
    for (ConservationListConfig list : lists) {
      if (list.getListId() == null || list.getListId().trim().isEmpty()) {
        throw new IllegalArgumentException("conservationLists: an entry has no listId");
      }
      String listId = list.getListId().trim();
      String solrField = list.solrField();
      if (fieldByListId.containsKey(listId)) {
        throw new IllegalArgumentException("conservationLists: " + listId + " is listed twice");
      }
      if (fieldByListId.containsValue(solrField)) {
        throw new IllegalArgumentException(
            "conservationLists: more than one list is indexed into " + solrField);
      }
      fieldByListId.put(listId, solrField);
    }
    return fieldByListId;
  }
}
