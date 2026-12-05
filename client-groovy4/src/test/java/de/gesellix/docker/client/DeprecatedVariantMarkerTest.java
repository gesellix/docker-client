package de.gesellix.docker.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ensures that the deprecated variant contains the marker resource at the place where the library looks for it.
 */
class DeprecatedVariantMarkerTest {

  @Test
  void variantContainsTheDeprecationMessage() {
    String message = DeprecatedArtifactVariant.message(DeprecatedArtifactVariant.class.getClassLoader());
    assertNotNull(message, "marker resource " + DeprecatedArtifactVariant.MARKER + " is missing");
    assertTrue(message.contains("-groovy-4 is deprecated"), message);
  }
}
