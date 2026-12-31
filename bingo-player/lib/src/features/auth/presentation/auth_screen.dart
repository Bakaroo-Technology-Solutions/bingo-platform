import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/platform/referral_invite.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/auth/data/auth_repository.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:package_info_plus/package_info_plus.dart';
import 'package:shared_preferences/shared_preferences.dart';

class AuthScreen extends ConsumerStatefulWidget {
  const AuthScreen({
    super.key,
    required this.sessionExpired,
    this.accountSuspended = false,
    this.sessionStorageUnavailable = false,
  });

  final bool sessionExpired;
  final bool accountSuspended;
  final bool sessionStorageUnavailable;

  @override
  ConsumerState<AuthScreen> createState() => _AuthScreenState();
}

class _AuthScreenState extends ConsumerState<AuthScreen> {
  static const String _lastLoginPhoneKey = 'player.last_login_phone';

  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _displayNameController = TextEditingController();
  final TextEditingController _phoneController = TextEditingController();
  final TextEditingController _pinController = TextEditingController();
  final TextEditingController _referralCodeController = TextEditingController();
  bool _registerMode = false;
  bool _showPin = false;
  bool _busy = false;
  bool _showReplaceSession = false;
  String? _errorMessage;
  ApiError? _apiError;
  bool _suspensionDialogOpen = false;
  bool _phoneEdited = false;
  late final Future<PackageInfo> _packageInfoFuture;

  @override
  void initState() {
    super.initState();
    _packageInfoFuture = PackageInfo.fromPlatform();
    _restoreLastLoginPhone();
    _restoreReferralCode();
    if (widget.accountSuspended) _scheduleSuspensionDialog();
  }

  Future<void> _restoreReferralCode() async {
    final code = await ReferralInvite.pendingCode();
    if (!mounted || code == null || _referralCodeController.text.isNotEmpty) {
      return;
    }
    _referralCodeController.text = code;
    setState(() {});
  }

  Future<void> _restoreLastLoginPhone() async {
    try {
      final preferences = await SharedPreferences.getInstance();
      final phone = preferences.getString(_lastLoginPhoneKey);
      if (!mounted || _phoneEdited || _phoneController.text.isNotEmpty) return;
      if (phone != null && phone.isNotEmpty) {
        _phoneController.text = phone;
        setState(() {});
      }
    } catch (_) {
      // Sign-in must remain usable when local preferences are unavailable.
    }
  }

  Future<void> _saveLastLoginPhone(String phone) async {
    try {
      final preferences = await SharedPreferences.getInstance();
      await preferences.setString(_lastLoginPhoneKey, phone);
    } catch (_) {
      // Remembering the phone number is optional and must not block sign-in.
    }
  }

  @override
  void didUpdateWidget(covariant AuthScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.accountSuspended && !oldWidget.accountSuspended) {
      _scheduleSuspensionDialog();
    }
  }

  void _scheduleSuspensionDialog() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _showSuspensionDialog();
    });
  }

  Future<void> _showSuspensionDialog() async {
    if (_suspensionDialogOpen) return;
    _suspensionDialogOpen = true;
    FocusScope.of(context).unfocus();
    try {
      await showDialog<void>(
        context: context,
        barrierDismissible: false,
        builder: (dialogContext) => AlertDialog(
          icon: const Icon(Icons.block_outlined),
          content: Text(
            AppLocalizations.of(dialogContext)!.errorAccountSuspended,
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialogContext).pop(),
              child: Text(
                MaterialLocalizations.of(dialogContext).okButtonLabel,
              ),
            ),
          ],
        ),
      );
    } finally {
      _suspensionDialogOpen = false;
    }
  }

  @override
  void dispose() {
    _displayNameController.dispose();
    _phoneController.dispose();
    _pinController.dispose();
    _referralCodeController.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final localizations = AppLocalizations.of(context)!;
    if (_busy) return;
    if (!_formKey.currentState!.validate()) {
      return;
    }

    setState(() {
      _busy = true;
      _errorMessage = null;
      _apiError = null;
      _showReplaceSession = false;
    });

    try {
      final repository = ref.read(authRepositoryProvider);
      final sessionController = ref.read(
        authSessionControllerProvider.notifier,
      );
      final requestPhone = _phoneController.text.trim();
      final pin = _pinController.text;
      if (!_registerMode) {
        await _saveLastLoginPhone(requestPhone);
      }
      final authResponse = _registerMode
          ? await repository.register(
              RegisterRequest(
                displayName: _displayNameController.text.trim(),
                phoneNumber: requestPhone,
                password: pin,
                referralCode: _referralCodeController.text,
              ),
            )
          : await repository.login(
              LoginRequest(phoneNumber: requestPhone, password: pin),
            );
      await sessionController.setSession(authResponse);
    } catch (error) {
      if (!mounted) return;
      final parsed = normalizeApiError(error);
      if (!parsed.cancelled && parsed.code == 'ACCOUNT_SUSPENDED') {
        setState(() => _busy = false);
        await _showSuspensionDialog();
        return;
      }
      setState(() {
        _apiError = parsed;
        _showReplaceSession =
            !_registerMode && parsed.code == 'PLAYER_ALREADY_LOGGED_IN';
        _errorMessage = parsed.cancelled
            ? null
            : parsed.userMessage(localizations);
      });
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  Future<void> _replacePlayerSession() async {
    if (_busy || !_formKey.currentState!.validate()) return;
    final localizations = AppLocalizations.of(context)!;
    setState(() {
      _busy = true;
      _errorMessage = null;
      _apiError = null;
      _showReplaceSession = false;
    });
    try {
      await _saveLastLoginPhone(_phoneController.text.trim());
      final response = await ref
          .read(authRepositoryProvider)
          .replacePlayerSession(
            LoginRequest(
              phoneNumber: _phoneController.text.trim(),
              password: _pinController.text,
            ),
          );
      await ref
          .read(authSessionControllerProvider.notifier)
          .setSession(response);
    } catch (error) {
      if (!mounted) return;
      final parsed = normalizeApiError(error);
      setState(() {
        _apiError = parsed;
        _showReplaceSession = parsed.code == 'PLAYER_ALREADY_LOGGED_IN';
        _errorMessage = parsed.cancelled
            ? null
            : parsed.userMessage(localizations);
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _showKeyboardAfterTap() {
    if (defaultTargetPlatform != TargetPlatform.iOS) return;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        SystemChannels.textInput.invokeMethod<void>('TextInput.show');
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final useLocalOrTestBackground = ref
        .watch(appConfigProvider)
        .isLocalOrTestEnvironment;
    final localizations = AppLocalizations.of(context)!;
    final displayNameError = fieldErrorMessage(
      _apiError,
      'displayName',
      localizations,
    );
    final phoneError = fieldErrorMessage(
      _apiError,
      'phoneNumber',
      localizations,
    );
    final passwordError =
        fieldErrorMessage(_apiError, 'password', localizations) ??
        fieldErrorMessage(_apiError, 'pin', localizations);
    final authLabelStyle = TextStyle(
      color: Theme.of(context).brightness == Brightness.dark
          ? Theme.of(context).colorScheme.onSurface
          : Theme.of(context).colorScheme.primary,
    );
    return Scaffold(
      backgroundColor: Theme.of(context).brightness == Brightness.dark
          ? Theme.of(context).scaffoldBackgroundColor
          : const Color(0xFFF5F1FF),
      body: SafeArea(
        child: Column(
          children: [
            Expanded(
              child: Center(
                child: SingleChildScrollView(
                  keyboardDismissBehavior:
                      ScrollViewKeyboardDismissBehavior.onDrag,
                  padding: const EdgeInsets.fromLTRB(20, 8, 20, 18),
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 480),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        if (useLocalOrTestBackground) ...[
                          Container(
                            key: const ValueKey('auth-testing-banner'),
                            alignment: Alignment.center,
                            padding: const EdgeInsets.symmetric(
                              horizontal: 12,
                              vertical: 7,
                            ),
                            decoration: BoxDecoration(
                              color: const Color(0xFFFFE078),
                              borderRadius: BorderRadius.circular(20),
                            ),
                            child: Text(
                              'TESTING',
                              style: Theme.of(context).textTheme.titleMedium
                                  ?.copyWith(
                                    color: const Color(0xFF1E293B),
                                    fontWeight: FontWeight.w900,
                                    fontSize: 11,
                                    letterSpacing: 2.1,
                                  ),
                            ),
                          ),
                          const SizedBox(height: 12),
                        ],
                        _AuthBrandHero(key: const ValueKey('auth-hero-header')),
                        const SizedBox(height: 16),
                        Padding(
                          key: const ValueKey('auth-hero-copy'),
                          padding: const EdgeInsets.symmetric(horizontal: 8),
                          child: Column(
                            children: [
                              Text(
                                _registerMode
                                    ? localizations.registerTitle
                                    : localizations.loginTitle,
                                textAlign: TextAlign.center,
                                style: Theme.of(context).textTheme.titleLarge
                                    ?.copyWith(
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.onSurface,
                                    ),
                              ),
                              const SizedBox(height: 4),
                              Text(
                                _registerMode
                                    ? localizations.registerSubtitle
                                    : localizations.loginSubtitle,
                                textAlign: TextAlign.center,
                                style: Theme.of(context).textTheme.bodyMedium
                                    ?.copyWith(
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.onSurfaceVariant,
                                    ),
                              ),
                            ],
                          ),
                        ),
                        if (widget.sessionExpired) ...[
                          const SizedBox(height: 12),
                          SectionCard(
                            child: Text(localizations.sessionExpired),
                          ),
                        ],
                        if (widget.sessionStorageUnavailable) ...[
                          const SizedBox(height: 12),
                          SectionCard(
                            child: Text(
                              localizations.sessionStorageUnavailable,
                            ),
                          ),
                        ],
                        const SizedBox(height: 16),
                        SectionCard(
                          child: Form(
                            key: _formKey,
                            autovalidateMode:
                                AutovalidateMode.onUserInteraction,
                            child: Column(
                              children: [
                                if (_registerMode) ...[
                                  TextFormField(
                                    key: const ValueKey(
                                      'auth-display-name-field',
                                    ),
                                    controller: _displayNameController,
                                    enabled: !_busy,
                                    onTap: _showKeyboardAfterTap,
                                    textInputAction: TextInputAction.next,
                                    maxLength: 120,
                                    onChanged: (_) => _clearStaleErrors(),
                                    onFieldSubmitted: (_) =>
                                        FocusScope.of(context).nextFocus(),
                                    decoration: InputDecoration(
                                      prefixIcon: const Icon(
                                        Icons.person_outline_rounded,
                                      ),
                                      labelText: localizations.displayNameLabel,
                                      labelStyle: authLabelStyle,
                                      floatingLabelStyle: authLabelStyle,
                                      errorText: displayNameError,
                                    ),
                                    validator: (value) =>
                                        value == null || value.trim().isEmpty
                                        ? localizations.displayNameRequired
                                        : null,
                                  ),
                                  const SizedBox(height: 12),
                                  TextFormField(
                                    key: const ValueKey(
                                      'auth-referral-code-field',
                                    ),
                                    controller: _referralCodeController,
                                    enabled: !_busy,
                                    onTap: _showKeyboardAfterTap,
                                    textCapitalization:
                                        TextCapitalization.characters,
                                    maxLength: 6,
                                    inputFormatters: [
                                      FilteringTextInputFormatter.allow(
                                        RegExp('[a-zA-Z0-9]'),
                                      ),
                                    ],
                                    decoration: InputDecoration(
                                      labelText:
                                          localizations.referralCodeOptional,
                                      labelStyle: authLabelStyle,
                                      floatingLabelStyle: authLabelStyle,
                                    ),
                                  ),
                                  const SizedBox(height: 12),
                                ],
                                TextFormField(
                                  key: const ValueKey('auth-phone-field'),
                                  controller: _phoneController,
                                  enabled: !_busy,
                                  onTap: _showKeyboardAfterTap,
                                  textInputAction: TextInputAction.next,
                                  keyboardType: TextInputType.phone,
                                  maxLength: 10,
                                  inputFormatters: [
                                    FilteringTextInputFormatter.digitsOnly,
                                  ],
                                  onChanged: (_) {
                                    _phoneEdited = true;
                                    _clearStaleErrors();
                                  },
                                  onFieldSubmitted: (_) =>
                                      FocusScope.of(context).nextFocus(),
                                  decoration: InputDecoration(
                                    prefixIcon: const Icon(
                                      Icons.phone_outlined,
                                    ),
                                    labelText: localizations.phoneLabel,
                                    labelStyle: authLabelStyle,
                                    floatingLabelStyle: authLabelStyle,
                                    errorText: phoneError,
                                  ),
                                  validator: (value) {
                                    final text = value?.trim() ?? '';
                                    if (text.isEmpty) {
                                      return localizations.phoneRequired;
                                    }
                                    if (!_isValidEthiopianPhone(text)) {
                                      return localizations.invalidPhone;
                                    }
                                    return null;
                                  },
                                ),
                                const SizedBox(height: 12),
                                TextFormField(
                                  key: const ValueKey('auth-password-field'),
                                  controller: _pinController,
                                  enabled: !_busy,
                                  onTap: _showKeyboardAfterTap,
                                  obscureText: !_showPin,
                                  keyboardType: TextInputType.number,
                                  maxLength: 6,
                                  inputFormatters: [
                                    FilteringTextInputFormatter.digitsOnly,
                                  ],
                                  textInputAction: TextInputAction.done,
                                  onChanged: (_) => _clearStaleErrors(),
                                  onFieldSubmitted: (_) => _submit(),
                                  decoration: InputDecoration(
                                    labelText: localizations.passwordLabel,
                                    labelStyle: authLabelStyle,
                                    floatingLabelStyle: authLabelStyle,
                                    errorText: passwordError,
                                    suffixIcon: IconButton(
                                      key: const ValueKey(
                                        'auth-pin-visibility',
                                      ),
                                      tooltip: _showPin
                                          ? localizations.hidePin
                                          : localizations.showPin,
                                      onPressed: _busy
                                          ? null
                                          : () => setState(
                                              () => _showPin = !_showPin,
                                            ),
                                      icon: Icon(
                                        _showPin
                                            ? Icons.visibility_off_outlined
                                            : Icons.visibility_outlined,
                                      ),
                                    ),
                                  ),
                                  validator: (value) {
                                    final text = value ?? '';
                                    if (text.isEmpty) {
                                      return localizations.passwordRequired;
                                    }
                                    if (!RegExp(r'^[0-9]{6}$').hasMatch(text)) {
                                      return localizations.passwordTooShort;
                                    }
                                    return null;
                                  },
                                ),
                                if (_errorMessage != null &&
                                    displayNameError == null &&
                                    phoneError == null &&
                                    passwordError == null) ...[
                                  const SizedBox(height: 12),
                                  Text(
                                    _errorMessage!,
                                    style: TextStyle(
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.error,
                                    ),
                                  ),
                                ],
                                if (_showReplaceSession) ...[
                                  const SizedBox(height: 10),
                                  OutlinedButton.icon(
                                    key: const ValueKey(
                                      'replace-player-session-button',
                                    ),
                                    onPressed: _busy
                                        ? null
                                        : _replacePlayerSession,
                                    icon: const Icon(Icons.devices_rounded),
                                    label: Text(
                                      localizations.signOutOtherDevice,
                                    ),
                                  ),
                                ],
                                const SizedBox(height: 16),
                                SizedBox(
                                  width: double.infinity,
                                  child: FilledButton(
                                    key: const ValueKey('auth-submit-button'),
                                    onPressed: _busy ? null : _submit,
                                    child: _busy
                                        ? const SizedBox(
                                            width: 18,
                                            height: 18,
                                            child: CircularProgressIndicator(
                                              strokeWidth: 2,
                                            ),
                                          )
                                        : Text(
                                            _registerMode
                                                ? localizations.createAccount
                                                : localizations.signIn,
                                          ),
                                  ),
                                ),
                                const SizedBox(height: 8),
                                TextButton(
                                  key: const ValueKey('auth-toggle-button'),
                                  onPressed: _busy
                                      ? null
                                      : () => setState(() {
                                          _registerMode = !_registerMode;
                                          _errorMessage = null;
                                          _apiError = null;
                                        }),
                                  child: Text(
                                    _registerMode
                                        ? localizations.switchToLogin
                                        : localizations.switchToRegister,
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
            _buildVersionFooter(),
          ],
        ),
      ),
    );
  }

  Widget _buildVersionFooter() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(24, 0, 24, 8),
      child: Align(
        alignment: Alignment.centerRight,
        child: FutureBuilder<PackageInfo>(
          future: _packageInfoFuture,
          builder: (context, snapshot) {
            final packageInfo = snapshot.data;
            final versionLabel = packageInfo == null
                ? snapshot.hasError
                      ? 'Version unavailable'
                      : null
                : 'v${packageInfo.version}+${packageInfo.buildNumber}';
            if (versionLabel == null) return const SizedBox.shrink();
            return Text(
              versionLabel,
              key: const ValueKey('auth-app-version'),
              style: Theme.of(context).textTheme.labelSmall?.copyWith(
                color: Theme.of(context).colorScheme.onSurfaceVariant,
              ),
            );
          },
        ),
      ),
    );
  }

  void _clearStaleErrors() {
    if (_apiError != null || _errorMessage != null) {
      setState(() {
        _apiError = null;
        _errorMessage = null;
      });
    }
  }
}

class _AuthBrandHero extends StatelessWidget {
  const _AuthBrandHero({super.key});

  static const _ballColors = [
    Color(0xFF42C87B),
    Color(0xFF52C4E8),
    Color(0xFF9A82E8),
    Color(0xFFEF6474),
    Color(0xFFFFA144),
  ];

  @override
  Widget build(BuildContext context) => Container(
    height: 179,
    clipBehavior: Clip.antiAlias,
    decoration: BoxDecoration(
      color: BingoGamePalette.plum,
      borderRadius: BorderRadius.circular(22),
    ),
    child: Stack(
      children: [
        const Positioned(
          left: -88,
          top: -70,
          child: _AuthHeroRing(size: 160, color: Color(0x20B6A9FF)),
        ),
        const Positioned(
          right: -72,
          bottom: -68,
          child: _AuthHeroRing(size: 150, color: Color(0x42FFDD84)),
        ),
        Center(
          child: FittedBox(
            fit: BoxFit.scaleDown,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(
                  'BINGO',
                  style: Theme.of(context).textTheme.headlineMedium?.copyWith(
                    color: BingoGamePalette.gold,
                    fontSize: 43,
                    fontWeight: FontWeight.w900,
                    letterSpacing: -2,
                    shadows: const [
                      Shadow(color: Color(0x66201844), offset: Offset(0, 3)),
                    ],
                  ),
                ),
                const SizedBox(height: 4),
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    const _EthiopianFlagMark(),
                    const SizedBox(width: 7),
                    Text(
                      'ETHIOPIA',
                      style: Theme.of(context).textTheme.labelMedium?.copyWith(
                        color: Colors.white,
                        fontWeight: FontWeight.w800,
                        letterSpacing: 4,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    for (var index = 0; index < 5; index++) ...[
                      if (index > 0) const SizedBox(width: 6),
                      Container(
                        width: 35,
                        height: 35,
                        alignment: Alignment.center,
                        decoration: BoxDecoration(
                          color: Colors.white,
                          shape: BoxShape.circle,
                          border: Border.all(
                            color: _ballColors[index],
                            width: 3,
                          ),
                          boxShadow: const [
                            BoxShadow(
                              color: Color(0x33000000),
                              offset: Offset(0, 3),
                            ),
                          ],
                        ),
                        child: Text(
                          'BINGO'[index],
                          style: const TextStyle(
                            color: BingoGamePalette.plum,
                            fontSize: 19,
                            fontWeight: FontWeight.w900,
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
              ],
            ),
          ),
        ),
      ],
    ),
  );
}

class _AuthHeroRing extends StatelessWidget {
  const _AuthHeroRing({required this.size, required this.color});

  final double size;
  final Color color;

  @override
  Widget build(BuildContext context) => IgnorePointer(
    child: Container(
      width: size,
      height: size,
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        border: Border.all(color: color, width: 22),
      ),
    ),
  );
}

class _EthiopianFlagMark extends StatelessWidget {
  const _EthiopianFlagMark();

  @override
  Widget build(BuildContext context) => ClipRRect(
    borderRadius: BorderRadius.circular(2),
    child: const SizedBox(
      width: 22,
      height: 10,
      child: Column(
        children: [
          Expanded(child: ColoredBox(color: Color(0xFF42C87B))),
          Expanded(child: ColoredBox(color: Color(0xFFFFE26B))),
          Expanded(child: ColoredBox(color: Color(0xFFEF645C))),
        ],
      ),
    ),
  );
}

bool _isValidEthiopianPhone(String value) {
  return RegExp(r'^0[79][0-9]{8}$').hasMatch(value);
}
