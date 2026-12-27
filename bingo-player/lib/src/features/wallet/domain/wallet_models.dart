import 'package:bingo_player/src/core/date_time/api_instant.dart';

class WalletBalance {
  const WalletBalance({
    required this.walletId,
    required this.currency,
    required this.availableBalance,
    required this.promotionalBalance,
    required this.totalBalance,
    required this.updatedAt,
    this.minimumDepositAmount = '0.01',
    this.maximumDepositAmount = '10000.00',
  });

  final int walletId;
  final String currency;
  final num availableBalance;
  final num promotionalBalance;
  final num totalBalance;
  final DateTime updatedAt;
  final String minimumDepositAmount;
  final String maximumDepositAmount;

  factory WalletBalance.fromJson(Map<String, dynamic> json) {
    return WalletBalance(
      walletId: (json['walletId'] as num?)?.toInt() ?? 0,
      currency: json['currency']?.toString() ?? '',
      availableBalance: json['availableBalance'] as num? ?? 0,
      promotionalBalance: json['promotionalBalance'] as num? ?? 0,
      totalBalance: json['totalBalance'] as num? ?? 0,
      updatedAt:
          tryParseApiInstant(json['updatedAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      minimumDepositAmount: json['minimumDepositAmount']?.toString() ?? '0.01',
      maximumDepositAmount:
          json['maximumDepositAmount']?.toString() ?? '10000.00',
    );
  }
}

class WalletTransaction {
  const WalletTransaction({
    required this.id,
    required this.operationId,
    required this.transactionType,
    required this.amount,
    required this.balanceBefore,
    required this.balanceAfter,
    this.transferableBalanceBefore,
    this.transferableBalanceAfter,
    this.promotionalBalanceBefore,
    this.promotionalBalanceAfter,
    required this.currency,
    required this.createdAt,
    this.referenceType,
    this.referenceId,
    this.note,
    this.metadataJson,
  });

  final int id;
  final String operationId;
  final String transactionType;
  final num amount;
  final num balanceBefore;
  final num balanceAfter;
  final num? transferableBalanceBefore;
  final num? transferableBalanceAfter;
  final num? promotionalBalanceBefore;
  final num? promotionalBalanceAfter;
  final String currency;
  final String? referenceType;
  final int? referenceId;
  final String? note;
  final String? metadataJson;
  final DateTime createdAt;

  factory WalletTransaction.fromJson(Map<String, dynamic> json) {
    return WalletTransaction(
      id: (json['id'] as num?)?.toInt() ?? 0,
      operationId: json['operationId']?.toString() ?? '',
      transactionType: json['transactionType']?.toString() ?? '',
      amount: json['amount'] as num? ?? 0,
      balanceBefore: json['balanceBefore'] as num? ?? 0,
      balanceAfter: json['balanceAfter'] as num? ?? 0,
      transferableBalanceBefore: json['transferableBalanceBefore'] as num?,
      transferableBalanceAfter: json['transferableBalanceAfter'] as num?,
      promotionalBalanceBefore: json['promotionalBalanceBefore'] as num?,
      promotionalBalanceAfter: json['promotionalBalanceAfter'] as num?,
      currency: json['currency']?.toString() ?? '',
      referenceType: json['referenceType']?.toString(),
      referenceId: (json['referenceId'] as num?)?.toInt(),
      note: json['note']?.toString(),
      metadataJson: json['metadataJson']?.toString(),
      createdAt:
          tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
    );
  }
}

class WalletRecipientLookup {
  const WalletRecipientLookup({
    required this.userId,
    required this.displayName,
    required this.normalizedPhone,
  });

  final int userId;
  final String displayName;
  final String normalizedPhone;

  factory WalletRecipientLookup.fromJson(Map<String, dynamic> json) {
    return WalletRecipientLookup(
      userId: (json['userId'] as num?)?.toInt() ?? 0,
      displayName: json['displayName']?.toString() ?? '',
      normalizedPhone: json['normalizedPhone']?.toString() ?? '',
    );
  }
}

class WalletTransferRequest {
  const WalletTransferRequest({
    required this.recipientPhoneNumber,
    required this.amount,
    required this.currency,
    this.note,
  });

  final String recipientPhoneNumber;
  final num amount;
  final String currency;
  final String? note;

  Map<String, dynamic> toJson() => {
    'recipientPhoneNumber': recipientPhoneNumber,
    'amount': amount,
    'currency': currency,
    'note': note,
  };

  factory WalletTransferRequest.fromJson(Map<String, dynamic> json) =>
      WalletTransferRequest(
        recipientPhoneNumber: json['recipientPhoneNumber'] as String,
        amount: json['amount'] as num,
        currency: json['currency'] as String,
        note: json['note'] as String?,
      );
}

class WalletTransferResponse {
  const WalletTransferResponse({
    required this.id,
    required this.operationId,
    required this.senderId,
    required this.senderPhoneNumber,
    required this.recipientId,
    required this.recipientPhoneNumber,
    required this.amount,
    required this.currency,
    required this.status,
    required this.senderBalanceBefore,
    required this.senderBalanceAfter,
    required this.recipientBalanceBefore,
    required this.recipientBalanceAfter,
    required this.createdAt,
    this.note,
    this.completedAt,
    this.failureReason,
  });

  final int id;
  final String operationId;
  final int senderId;
  final String senderPhoneNumber;
  final int recipientId;
  final String recipientPhoneNumber;
  final num amount;
  final String currency;
  final String status;
  final num senderBalanceBefore;
  final num senderBalanceAfter;
  final num recipientBalanceBefore;
  final num recipientBalanceAfter;
  final String? note;
  final DateTime createdAt;
  final DateTime? completedAt;
  final String? failureReason;

  factory WalletTransferResponse.fromJson(Map<String, dynamic> json) {
    return WalletTransferResponse(
      id: (json['id'] as num?)?.toInt() ?? 0,
      operationId: json['operationId']?.toString() ?? '',
      senderId: (json['senderId'] as num?)?.toInt() ?? 0,
      senderPhoneNumber: json['senderPhoneNumber']?.toString() ?? '',
      recipientId: (json['recipientId'] as num?)?.toInt() ?? 0,
      recipientPhoneNumber: json['recipientPhoneNumber']?.toString() ?? '',
      amount: json['amount'] as num? ?? 0,
      currency: json['currency']?.toString() ?? '',
      status: json['status']?.toString() ?? '',
      senderBalanceBefore: json['senderBalanceBefore'] as num? ?? 0,
      senderBalanceAfter: json['senderBalanceAfter'] as num? ?? 0,
      recipientBalanceBefore: json['recipientBalanceBefore'] as num? ?? 0,
      recipientBalanceAfter: json['recipientBalanceAfter'] as num? ?? 0,
      note: json['note']?.toString(),
      createdAt:
          tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      completedAt: tryParseApiInstant(json['completedAt']?.toString() ?? ''),
      failureReason: json['failureReason']?.toString(),
    );
  }
}

class WalletOwnTransfer {
  const WalletOwnTransfer({
    required this.id,
    required this.operationId,
    required this.recipientPhoneNumber,
    required this.amount,
    required this.currency,
    required this.status,
    required this.createdAt,
    this.completedAt,
  });

  final int id;
  final String operationId;
  final String recipientPhoneNumber;
  final num amount;
  final String currency;
  final String status;
  final DateTime createdAt;
  final DateTime? completedAt;

  factory WalletOwnTransfer.fromJson(Map<String, dynamic> json) =>
      WalletOwnTransfer(
        id: (json['id'] as num?)?.toInt() ?? 0,
        operationId: json['operationId']?.toString() ?? '',
        recipientPhoneNumber: json['recipientPhoneNumber']?.toString() ?? '',
        amount: json['amount'] as num? ?? 0,
        currency: json['currency']?.toString() ?? '',
        status: json['status']?.toString() ?? '',
        createdAt:
            tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
            DateTime.fromMillisecondsSinceEpoch(0),
        completedAt: tryParseApiInstant(json['completedAt']?.toString() ?? ''),
      );
}

class PaymentInstructions {
  const PaymentInstructions({
    required this.providerName,
    required this.businessAccount,
    required this.paymentInstructions,
    required this.currency,
  });

  final String providerName;
  final String businessAccount;
  final String paymentInstructions;
  final String currency;

  factory PaymentInstructions.fromJson(Map<String, dynamic> json) {
    return PaymentInstructions(
      providerName: json['providerName']?.toString() ?? '',
      businessAccount: json['businessAccount']?.toString() ?? '',
      paymentInstructions: json['paymentInstructions']?.toString() ?? '',
      currency: json['currency']?.toString() ?? '',
    );
  }
}

class DepositReceivingAccount {
  const DepositReceivingAccount({
    required this.id,
    required this.paymentProviderCode,
    required this.bankName,
    required this.accountNumber,
    required this.accountHolderName,
    required this.currency,
  });

  final int id;
  final String paymentProviderCode;
  final String bankName;
  final String accountNumber;
  final String accountHolderName;
  final String currency;

  factory DepositReceivingAccount.fromJson(Map<String, dynamic> json) =>
      DepositReceivingAccount(
        id: (json['id'] as num?)?.toInt() ?? 0,
        paymentProviderCode: json['paymentProviderCode']?.toString() ?? '',
        bankName: json['bankName']?.toString() ?? '',
        accountNumber: json['accountNumber']?.toString() ?? '',
        accountHolderName: json['accountHolderName']?.toString() ?? '',
        currency: json['currency']?.toString() ?? '',
      );
}

class DepositClaim {
  const DepositClaim({
    required this.id,
    required this.operationId,
    required this.playerId,
    required this.submittedCashAmount,
    required this.currency,
    required this.conversionRateSnapshot,
    required this.calculatedCreditAmount,
    required this.normalizedTelebirrReference,
    required this.status,
    required this.submittedAt,
    this.verificationMode = 'MANUAL',
    this.paymentProgress = 'WAITING_FOR_PAYMENT',
    this.reviewedBy,
    this.reviewedAt,
    this.reviewNote,
    this.paymentInstructions,
  });

  final int id;
  final String operationId;
  final int playerId;
  final num submittedCashAmount;
  final String currency;
  final num conversionRateSnapshot;
  final num calculatedCreditAmount;
  final String normalizedTelebirrReference;
  final String status;
  final DateTime submittedAt;
  final String verificationMode;
  final String paymentProgress;
  final int? reviewedBy;
  final DateTime? reviewedAt;
  final String? reviewNote;
  final PaymentInstructions? paymentInstructions;

  String get displayStatus =>
      status == 'APPROVED' || status == 'REJECTED' ? status : 'PENDING';

  factory DepositClaim.fromJson(Map<String, dynamic> json) {
    final verificationMode = json['verificationMode']?.toString() ?? 'MANUAL';
    return DepositClaim(
      id: (json['id'] as num?)?.toInt() ?? 0,
      operationId: json['operationId']?.toString() ?? '',
      playerId: (json['playerId'] as num?)?.toInt() ?? 0,
      submittedCashAmount: json['submittedCashAmount'] as num? ?? 0,
      currency: json['currency']?.toString() ?? '',
      conversionRateSnapshot: json['conversionRateSnapshot'] as num? ?? 0,
      calculatedCreditAmount: json['calculatedCreditAmount'] as num? ?? 0,
      normalizedTelebirrReference:
          json['normalizedTelebirrReference']?.toString() ?? '',
      status: json['status']?.toString() ?? '',
      verificationMode: verificationMode,
      paymentProgress:
          json['paymentProgress']?.toString() ??
          (verificationMode == 'SMS_ASSISTED'
              ? 'PAYMENT_MATCHED'
              : 'WAITING_FOR_PAYMENT'),
      submittedAt:
          tryParseApiInstant(json['submittedAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      reviewedBy: (json['reviewedBy'] as num?)?.toInt(),
      reviewedAt: tryParseApiInstant(json['reviewedAt']?.toString() ?? ''),
      reviewNote: json['reviewNote']?.toString(),
      paymentInstructions: json['paymentInstructions'] is Map
          ? PaymentInstructions.fromJson(
              Map<String, dynamic>.from(json['paymentInstructions'] as Map),
            )
          : null,
    );
  }
}

class DepositRequest {
  const DepositRequest({
    this.receivingBankAccountId,
    required this.submittedCashAmount,
    required this.currency,
    required this.telebirrReference,
    this.payerPhoneNumber,
    this.recipientAccountSuffix,
    this.playerTransactionAt,
    this.submissionMethod = 'MANUAL',
  });

  final int? receivingBankAccountId;
  final num submittedCashAmount;
  final String currency;
  final String telebirrReference;
  final String? payerPhoneNumber;
  final String? recipientAccountSuffix;
  final DateTime? playerTransactionAt;
  final String submissionMethod;

  Map<String, dynamic> toJson() => {
    if (receivingBankAccountId != null)
      'receivingBankAccountId': receivingBankAccountId,
    'submittedCashAmount': submittedCashAmount,
    'currency': currency,
    'telebirrReference': telebirrReference,
    'submissionMethod': submissionMethod,
    if (payerPhoneNumber != null && payerPhoneNumber!.trim().isNotEmpty)
      'payerPhoneNumber': payerPhoneNumber!.trim(),
    if (recipientAccountSuffix != null)
      'recipientAccountSuffix': recipientAccountSuffix,
    if (playerTransactionAt != null)
      'playerTransactionAt': playerTransactionAt!.toUtc().toIso8601String(),
  };
}

class WithdrawalRequest {
  const WithdrawalRequest({
    required this.amount,
    required this.currency,
    required this.destinationType,
    required this.accountName,
    this.phoneNumber,
    this.bankName,
    this.accountNumber,
  });
  final num amount;
  final String currency;
  final String destinationType;
  final String accountName;
  final String? phoneNumber;
  final String? bankName;
  final String? accountNumber;
  Map<String, dynamic> toJson() => {
    'amount': amount,
    'currency': currency,
    'destinationType': destinationType,
    'accountName': accountName,
    'phoneNumber': phoneNumber,
    'bankName': bankName,
    'accountNumber': accountNumber,
  };

  factory WithdrawalRequest.fromJson(Map<String, dynamic> json) =>
      WithdrawalRequest(
        amount: json['amount'] as num,
        currency: json['currency']?.toString() ?? 'ETB',
        destinationType: json['destinationType']?.toString() ?? 'TELEBIRR',
        accountName: json['accountName']?.toString() ?? '',
        phoneNumber: json['phoneNumber']?.toString(),
        bankName: json['bankName']?.toString(),
        accountNumber: json['accountNumber']?.toString(),
      );
}

class WalletWithdrawal {
  const WalletWithdrawal({
    required this.id,
    required this.amount,
    required this.currency,
    required this.destinationType,
    required this.accountName,
    required this.status,
    required this.createdAt,
    this.phoneNumber,
    this.bankName,
    this.accountNumber,
    this.transferReference,
    this.reviewNote,
  });
  final int id;
  final num amount;
  final String currency;
  final String destinationType;
  final String accountName;
  final String status;
  final DateTime createdAt;
  final String? phoneNumber;
  final String? bankName;
  final String? accountNumber;
  final String? transferReference;
  final String? reviewNote;
  factory WalletWithdrawal.fromJson(Map<String, dynamic> j) => WalletWithdrawal(
    id: (j['id'] as num?)?.toInt() ?? 0,
    amount: j['amount'] as num? ?? 0,
    currency: j['currency']?.toString() ?? '',
    destinationType: j['destinationType']?.toString() ?? '',
    accountName: j['accountName']?.toString() ?? '',
    status: j['status']?.toString() ?? '',
    createdAt:
        tryParseApiInstant(j['createdAt']?.toString() ?? '') ??
        DateTime.fromMillisecondsSinceEpoch(0),
    phoneNumber: j['phoneNumber']?.toString(),
    bankName: j['bankName']?.toString(),
    accountNumber: j['accountNumber']?.toString(),
    transferReference: j['transferReference']?.toString(),
    reviewNote: j['reviewNote']?.toString(),
  );
}
