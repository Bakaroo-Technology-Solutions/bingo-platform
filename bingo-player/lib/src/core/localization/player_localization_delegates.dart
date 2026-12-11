import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

const playerLocalizationDelegates = <LocalizationsDelegate<dynamic>>[
  AppLocalizations.delegate,
  _TigrinyaMaterialDelegate(),
  _TigrinyaCupertinoDelegate(),
  _TigrinyaWidgetsDelegate(),
  _TigrinyaFallbackDelegate<MaterialLocalizations>(
    GlobalMaterialLocalizations.delegate,
  ),
  _TigrinyaFallbackDelegate<CupertinoLocalizations>(
    GlobalCupertinoLocalizations.delegate,
  ),
  GlobalWidgetsLocalizations.delegate,
];

class _TigrinyaMaterialDelegate
    extends LocalizationsDelegate<MaterialLocalizations> {
  const _TigrinyaMaterialDelegate();

  @override
  bool isSupported(Locale locale) => locale.languageCode == 'ti';

  @override
  Future<MaterialLocalizations> load(Locale locale) async =>
      const _TigrinyaMaterialLocalizations();

  @override
  bool shouldReload(_TigrinyaMaterialDelegate old) => false;
}

class _TigrinyaMaterialLocalizations extends DefaultMaterialLocalizations {
  const _TigrinyaMaterialLocalizations();

  @override
  String get openAppDrawerTooltip => 'ናይ ምርጫ ምናሌ ክፈት';

  @override
  String get backButtonTooltip => 'ተመለስ';

  @override
  String get clearButtonTooltip => 'ኣጽርይ';

  @override
  String get closeButtonTooltip => 'ዕጸው';

  @override
  String get deleteButtonTooltip => 'ሰርዝ';

  @override
  String get moreButtonTooltip => 'ተወሳኺ';

  @override
  String get firstPageTooltip => 'ናይ መጀመርታ ገጽ';

  @override
  String get lastPageTooltip => 'ናይ መወዳእታ ገጽ';

  @override
  String get nextPageTooltip => 'ዝቕጽል ገጽ';

  @override
  String get previousPageTooltip => 'ዝሓለፈ ገጽ';

  @override
  String get cancelButtonLabel => 'ሰርዝ';

  @override
  String get closeButtonLabel => 'ዕጸው';

  @override
  String get continueButtonLabel => 'ቀጽል';

  @override
  String get copyButtonLabel => 'ቅዳሕ';

  @override
  String get cutButtonLabel => 'ቁረጽ';

  @override
  String get pasteButtonLabel => 'ለጥፍ';

  @override
  String get selectAllButtonLabel => 'ኩሉ ምረጽ';

  @override
  String get okButtonLabel => 'እሺ';

  @override
  String get modalBarrierDismissLabel => 'ዕጸው';

  @override
  String get menuDismissLabel => 'ምናሌ ዕጸው';

  @override
  String get drawerLabel => 'ናይ ምርጫ ምናሌ';

  @override
  String get dialogLabel => 'መስኮት';

  @override
  String get alertDialogLabel => 'መጠንቀቕታ';

  @override
  String get searchFieldLabel => 'ድለ';

  @override
  String get rowsPerPageTitle => 'በብገጽ ዝርዝር፦';

  @override
  String pageRowsInfoTitle(
    int firstRow,
    int lastRow,
    int rowCount,
    bool rowCountIsApproximate,
  ) {
    final total = rowCountIsApproximate ? '$rowCount+' : '$rowCount';
    return '$firstRow–$lastRow ካብ $total';
  }

  @override
  String selectedRowCountTitle(int selectedRowCount) =>
      '$selectedRowCount ተመሪጾም';

  @override
  String tabLabel({required int tabIndex, required int tabCount}) =>
      'ክፍሊ $tabIndex ካብ $tabCount';

  @override
  String get dateHelpText => 'ወርሒ/መዓልቲ/ዓመት';

  @override
  String get dateInputLabel => 'ቀን ኣእቱ';

  @override
  String get datePickerHelpText => 'ቀን ምረጽ';

  @override
  String get dateRangePickerHelpText => 'ክልል ቀን ምረጽ';

  @override
  String get invalidDateFormatLabel => 'ቅርጺ ቀን ቅኑዕ ኣይኮነን';

  @override
  String get dateOutOfRangeLabel => 'እቲ ቀን ካብ ዝፍቀድ ክልል ወጻኢ እዩ';

  @override
  String get saveButtonLabel => 'ዓቅብ';
}

class _TigrinyaCupertinoDelegate
    extends LocalizationsDelegate<CupertinoLocalizations> {
  const _TigrinyaCupertinoDelegate();

  @override
  bool isSupported(Locale locale) => locale.languageCode == 'ti';

  @override
  Future<CupertinoLocalizations> load(Locale locale) async =>
      const _TigrinyaCupertinoLocalizations();

  @override
  bool shouldReload(_TigrinyaCupertinoDelegate old) => false;
}

class _TigrinyaCupertinoLocalizations extends DefaultCupertinoLocalizations {
  const _TigrinyaCupertinoLocalizations();

  @override
  String get todayLabel => 'ሎሚ';

  @override
  String get alertDialogLabel => 'መጠንቀቕታ';

  @override
  String tabSemanticsLabel({required int tabIndex, required int tabCount}) =>
      'ክፍሊ $tabIndex ካብ $tabCount';

  @override
  String get cutButtonLabel => 'ቁረጽ';

  @override
  String get copyButtonLabel => 'ቅዳሕ';

  @override
  String get pasteButtonLabel => 'ለጥፍ';

  @override
  String get clearButtonLabel => 'ኣጽርይ';

  @override
  String get selectAllButtonLabel => 'ኩሉ ምረጽ';

  @override
  String get searchTextFieldPlaceholderLabel => 'ድለ';

  @override
  String get modalBarrierDismissLabel => 'ዕጸው';

  @override
  String get menuDismissLabel => 'ምናሌ ዕጸው';

  @override
  String get cancelButtonLabel => 'ሰርዝ';

  @override
  String get backButtonLabel => 'ተመለስ';
}

class _TigrinyaWidgetsDelegate
    extends LocalizationsDelegate<WidgetsLocalizations> {
  const _TigrinyaWidgetsDelegate();

  @override
  bool isSupported(Locale locale) => locale.languageCode == 'ti';

  @override
  Future<WidgetsLocalizations> load(Locale locale) async =>
      const _TigrinyaWidgetsLocalizations();

  @override
  bool shouldReload(_TigrinyaWidgetsDelegate old) => false;
}

class _TigrinyaWidgetsLocalizations extends DefaultWidgetsLocalizations {
  const _TigrinyaWidgetsLocalizations();

  @override
  String get reorderItemUp => 'ናብ ላዕሊ ኣንቀሳቕስ';

  @override
  String get reorderItemDown => 'ናብ ታሕቲ ኣንቀሳቕስ';

  @override
  String get reorderItemLeft => 'ናብ ጸጋም ኣንቀሳቕስ';

  @override
  String get reorderItemRight => 'ናብ የማን ኣንቀሳቕስ';

  @override
  String get reorderItemToEnd => 'ናብ መወዳእታ ኣንቀሳቕስ';

  @override
  String get reorderItemToStart => 'ናብ መጀመርታ ኣንቀሳቕስ';

  @override
  String get searchResultsFound => 'ውጽኢት ፍለጋ ተረኺቡ';

  @override
  String get noResultsFound => 'ውጽኢት ኣይተረኽበን';

  @override
  String get copyButtonLabel => 'ቅዳሕ';

  @override
  String get cutButtonLabel => 'ቁረጽ';

  @override
  String get pasteButtonLabel => 'ለጥፍ';

  @override
  String get selectAllButtonLabel => 'ኩሉ ምረጽ';

  @override
  String get lookUpButtonLabel => 'ትርጉም ርአ';

  @override
  String get searchWebButtonLabel => 'ኣብ ዌብ ድለ';

  @override
  String get shareButtonLabel => 'ኣካፍል';
}

class _TigrinyaFallbackDelegate<T> extends LocalizationsDelegate<T> {
  const _TigrinyaFallbackDelegate(this.delegate);

  final LocalizationsDelegate<T> delegate;

  @override
  bool isSupported(Locale locale) =>
      locale.languageCode == 'ti' || delegate.isSupported(locale);

  @override
  Future<T> load(Locale locale) =>
      delegate.load(locale.languageCode == 'ti' ? const Locale('en') : locale);

  @override
  bool shouldReload(_TigrinyaFallbackDelegate<T> old) => false;
}
