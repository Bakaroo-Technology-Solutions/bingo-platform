import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';

String localizedWinClaimStatus(
  AppLocalizations localizations,
  WinClaimRecord claim,
) {
  switch (claim.prizeStatus?.toUpperCase()) {
    case 'SETTLED':
      return localizations.prizePaid;
    case 'EXPIRED':
      return localizations.prizeExpired;
    case 'VOID':
      return localizations.prizeVoid;
  }
  return switch (claim.status.toUpperCase()) {
    'PENDING_REVIEW' => localizations.claimPatternPending,
    'APPROVED' =>
      claim.prizeStatus?.toUpperCase() == 'PENDING'
          ? localizations.statusPending
          : localizations.claimPatternApproved,
    'REJECTED' => localizations.claimPatternRejected,
    'FAILED_SERVER_VALIDATION' => localizations.claimPatternFailed,
    'DISQUALIFIED' => localizations.claimPatternFailed,
    'EXPIRED' => localizations.prizeExpired,
    'VOID' => localizations.prizeVoid,
    _ => localizations.statusPending,
  };
}
