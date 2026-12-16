package com.bakaroo.bingo.backend.feature.community.dto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

class JoinPrivateGameValidationTest {
  @Test
  void acceptsGeneratedCodesAndUnexpiredLegacyCodeShapes() {
    var validatorFactory = Validation.buildDefaultValidatorFactory();
    try {
      var validator = validatorFactory.getValidator();

      assertTrue(validator.validate(new CommunityDtos.JoinPrivateGame("100000")).isEmpty());
      assertTrue(validator.validate(new CommunityDtos.JoinPrivateGame("999999")).isEmpty());
      assertTrue(
          validator
              .validate(new CommunityDtos.JoinPrivateGame("ABCDEFGH234567"))
              .isEmpty());
    } finally {
      validatorFactory.close();
    }
  }

  @Test
  void rejectsMalformedInvitationCodes() {
    var validatorFactory = Validation.buildDefaultValidatorFactory();
    try {
      var validator = validatorFactory.getValidator();

      assertFalse(validator.validate(new CommunityDtos.JoinPrivateGame("12345")).isEmpty());
      assertFalse(validator.validate(new CommunityDtos.JoinPrivateGame("012345")).isEmpty());
      assertFalse(validator.validate(new CommunityDtos.JoinPrivateGame("ABCDEF")).isEmpty());
    } finally {
      validatorFactory.close();
    }
  }
}
