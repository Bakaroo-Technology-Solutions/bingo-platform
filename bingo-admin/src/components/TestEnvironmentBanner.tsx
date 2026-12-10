import { Box, Typography } from "@mui/material";
import {
  isTestEnvironment,
  testEnvironmentBannerHeight,
} from "../config/environment";

export function TestEnvironmentBanner() {
  if (!isTestEnvironment) return null;

  return (
    <Box
      role="status"
      aria-label="TESTING Environment"
      sx={{
        gridColumn: "1 / -1",
        minHeight: testEnvironmentBannerHeight,
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        px: 2,
        py: 0.5,
        bgcolor: "#8a6d00",
        color: "#fff",
      }}
    >
      <Typography
        variant="h5"
        sx={{
          color: "inherit",
          fontSize: { xs: "1.25rem", sm: "1.5rem" },
          fontWeight: 900,
          lineHeight: 1.2,
          textAlign: "center",
        }}
      >
        TESTING Environment
      </Typography>
    </Box>
  );
}
