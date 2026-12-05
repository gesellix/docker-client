package de.gesellix.docker.client.node;

import de.gesellix.docker.client.system.ManageSystem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

public class NodeUtil {

  private ManageSystem manageSystem;

  public NodeUtil(ManageSystem manageSystem) {
    this.manageSystem = manageSystem;
  }

  public ManageSystem getManageSystem() {
    return manageSystem;
  }

  public void setManageSystem(ManageSystem manageSystem) {
    this.manageSystem = manageSystem;
  }

  /**
   * Resolves the node reference "self" to the id of the current node.
   *
   * @param nodeFilter a String, a String[] or a Collection of Strings. Other values are returned unchanged.
   * @return a String for a String argument, a List for array or Collection arguments.
   */
  public Object resolveNodeId(Object nodeFilter) {
    if (nodeFilter instanceof String) {
      return resolve((String) nodeFilter);
    }
    if (nodeFilter instanceof String[]) {
      return resolveAll(Arrays.asList((String[]) nodeFilter));
    }
    if (nodeFilter instanceof Collection) {
      return resolveAll((Collection<?>) nodeFilter);
    }
    return nodeFilter;
  }

  private List<String> resolveAll(Collection<?> refs) {
    List<String> resolved = new ArrayList<>(refs.size());
    for (Object ref : refs) {
      resolved.add(resolve((String) ref));
    }
    return resolved;
  }

  private String resolve(String ref) {
    return "self".equals(ref) ? ownNodeId() : ref;
  }

  private String ownNodeId() {
    return manageSystem.info().getContent().getSwarm().getNodeID();
  }
}
