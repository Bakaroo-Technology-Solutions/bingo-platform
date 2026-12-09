import unittest
from datetime import datetime, timezone

from prepare_ios_provisioning_profile import validate_profile_metadata


PROFILE_UUID = "123e4567-e89b-12d3-a456-426614174000"
BUNDLE_ID = "test.com.bakaroo.bingo.bingoApp"
TEAM_ID = "5YW3888543"


def profile_metadata():
    return {
        "UUID": PROFILE_UUID,
        "ApplicationIdentifierPrefix": ["ABCDE12345"],
        "TeamIdentifier": [TEAM_ID],
        "Entitlements": {
            "application-identifier": f"ABCDE12345.{BUNDLE_ID}",
        },
        "ExpirationDate": datetime(2030, 1, 1, tzinfo=timezone.utc),
    }


class PrepareIosProvisioningProfileTest(unittest.TestCase):
    def test_accepts_matching_unexpired_profile(self):
        self.assertEqual(
            validate_profile_metadata(profile_metadata(), BUNDLE_ID, TEAM_ID),
            PROFILE_UUID,
        )

    def test_rejects_profile_for_another_bundle_id(self):
        with self.assertRaisesRegex(ValueError, "does not match IOS_BUNDLE_ID"):
            validate_profile_metadata(
                profile_metadata(),
                "com.bakaroo.bingo.bingoApp",
                TEAM_ID,
            )

    def test_rejects_profile_from_another_team(self):
        with self.assertRaisesRegex(ValueError, "belongs to team"):
            validate_profile_metadata(profile_metadata(), BUNDLE_ID, "OTHERTEAM1")


if __name__ == "__main__":
    unittest.main()
