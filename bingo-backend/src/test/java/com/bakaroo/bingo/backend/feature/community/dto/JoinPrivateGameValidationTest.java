package com.bakaroo.bingo.backend.feature.community.dto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

class JoinPrivateGameValidationTest {
  @Test
  void boundsRequestSizeAndLeavesInviteCodeSemanticsToTheJoinService() {
    var validatorFactory = Validation.buildDefaultValidatorFactory();
    try {
      var validator = validatorFactory.getValidator();

      assertTrue(validator.validate(new CommunityDtos.JoinPrivateGame("100000")).isEmpty());
      assertTrue(validator.validate(new CommunityDtos.JoinPrivateGame("999999")).isEmpty());
      assertTrue(
          validator
              .validate(new CommunityDtos.JoinPrivateGame("ABCDEFGH234567"))
              .isEmpty());
      assertTrue(validator.validate(new CommunityDtos.JoinPrivateGame("424235325")).isEmpty());
      assertFalse(validator.validate(new CommunityDtos.JoinPrivateGame(" ")).isEmpty());
      assertFalse(
          validator
              .validate(new CommunityDtos.JoinPrivateGame("A".repeat(25)))
              .isEmpty());
    } finally {
      validatorFactory.close();
    }
  }
}
