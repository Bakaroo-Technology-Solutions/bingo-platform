import { Box, Stack, Tooltip, Typography, useTheme } from "@mui/material";
import { useTranslation } from "react-i18next";
import { formatAmount } from "../../utils/moneyFormatting";

export interface TrendSeries {
  label: string;
  color: string;
  values: Array<number | string | null>;
}

export function TrendChart({ title, dates, series, money = false }: {
  title: string;
  dates: string[];
  series: TrendSeries[];
  money?: boolean;
}) {
  const { t, i18n } = useTranslation();
  const theme = useTheme();
  const locale = i18n.resolvedLanguage === "am" ? "am-ET" : "en-ET";
  const formatDate = (date: string) => new Intl.DateTimeFormat(locale, {
    timeZone: "UTC", month: "short", day: "numeric",
  }).format(new Date(`${date}T00:00:00Z`));
  const formatValue = (value: number | string | null) => value == null ? t("Unavailable")
    : money ? formatAmount(value, locale, t("Unavailable"))
      : new Intl.NumberFormat(locale).format(Number(value));
  const numeric = series.flatMap((item) => item.values)
    .filter((value) => value != null && Number.isFinite(Number(value)))
    .map(Number);
  const width = 680;
  const left = 58;
  const right = 16;
  const top = 12;
  const bottom = 28;
  const height = 204;
  const plotWidth = width - left - right;
  const plotHeight = height - top - bottom;
  const observedMax = Math.max(1, ...numeric);
  const max = money ? observedMax : Math.max(2, Math.ceil(observedMax / 2) * 2);
  const x = (index: number) => left + (dates.length <= 1 ? plotWidth / 2 : index * plotWidth / (dates.length - 1));
  const y = (value: number) => top + plotHeight * (1 - value / max);
  const paths = (values: TrendSeries["values"]) => {
    const segments: string[] = [];
    let segment: string[] = [];
    values.forEach((value, index) => {
      if (value == null || !Number.isFinite(Number(value))) {
        if (segment.length) segments.push(segment.join(" "));
        segment = [];
      } else {
        segment.push(`${x(index)},${y(Number(value))}`);
      }
    });
    if (segment.length) segments.push(segment.join(" "));
    return segments;
  };
  if (dates.length === 0 || numeric.length === 0) {
    return <Typography role="status" variant="body2" color="text.secondary">{t("No trend data available.")}</Typography>;
  }
  const tickIndices = [...new Set([0, Math.floor((dates.length - 1) / 2), dates.length - 1])];
  return (
    <Box component="figure" sx={{ m: 0, minWidth: 0 }}>
      <Stack component="figcaption" direction="row" flexWrap="wrap" alignItems="center" gap={1.5} sx={{ mb: 0.5 }}>
        <Typography variant="subtitle2" fontWeight={650}>{title}</Typography>
        {series.map((item) => (
          <Stack key={item.label} direction="row" alignItems="center" gap={0.5}>
            <Box aria-hidden="true" sx={{ width: 12, height: 3, bgcolor: item.color }} />
            <Typography variant="caption" color="text.secondary">{item.label}</Typography>
          </Stack>
        ))}
      </Stack>
      <Box component="svg" viewBox={`0 0 ${width} ${height}`} role="group"
        aria-label={`${title}. ${money ? t("Amounts in ETB") : t("Counts")}. ${t("Use the chart points for daily values.")}`}
        sx={{ width: "100%", height: "auto", display: "block", overflow: "visible" }}>
        {[0, 0.5, 1].map((fraction) => (
          <g key={fraction}>
            <line x1={left} x2={width - right} y1={y(max * fraction)} y2={y(max * fraction)}
              stroke={theme.palette.divider} strokeWidth="1" />
            <text x={left - 7} y={y(max * fraction) + 4} textAnchor="end" fontSize="11"
              fill={theme.palette.text.secondary}>{new Intl.NumberFormat(locale, { notation: "compact", maximumFractionDigits: 1 }).format(max * fraction)}</text>
          </g>
        ))}
        {tickIndices.map((index) => (
          <text key={index} x={x(index)} y={height - 5} textAnchor={index === 0 ? "start" : index === dates.length - 1 ? "end" : "middle"}
            fontSize="11" fill={theme.palette.text.secondary}>{formatDate(dates[index])}</text>
        ))}
        {series.map((item) => paths(item.values).map((points, index) => (
          <polyline key={`${item.label}-${index}`} points={points} fill="none" stroke={item.color}
            strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" />
        )))}
        {series.flatMap((item) => item.values.map((value, index) =>
          value == null || !Number.isFinite(Number(value)) ? null :
            <circle key={`${item.label}-${index}`} cx={x(index)} cy={y(Number(value))} r="2.5" fill={item.color} />))}
        {dates.map((date, index) => (
          <Tooltip key={date} arrow title={<Box>
            <strong>{formatDate(date)}</strong>
            {series.map((item) => <div key={item.label}>{item.label}: {formatValue(item.values[index] ?? null)}</div>)}
          </Box>}>
            <rect x={Math.max(left, x(index) - Math.min(12, plotWidth / dates.length / 2))}
              y={top} width={Math.max(6, Math.min(24, plotWidth / dates.length))} height={plotHeight}
              fill="transparent" tabIndex={0} role="img"
              aria-label={`${formatDate(date)}: ${series.map((item) => `${item.label} ${formatValue(item.values[index] ?? null)}`).join(", ")}`}
              style={{ cursor: "crosshair", outlineColor: theme.palette.primary.main }} />
          </Tooltip>
        ))}
      </Box>
    </Box>
  );
}
