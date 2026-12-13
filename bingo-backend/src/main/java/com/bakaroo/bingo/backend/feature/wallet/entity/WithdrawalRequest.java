package com.bakaroo.bingo.backend.feature.wallet.entity;

import com.bakaroo.bingo.backend.feature.user.entity.User;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name="wallet_withdrawal_requests", indexes={@Index(name="idx_withdrawals_status_created",columnList="status,created_at"),@Index(name="idx_withdrawals_player_created",columnList="player_id,created_at")})
public class WithdrawalRequest {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="player_id",nullable=false) private User player;
 @Column(name="operation_id",nullable=false,length=36,unique=true) private String operationId;
 @Column(nullable=false,precision=19,scale=2) private BigDecimal amount;
 @Column(nullable=false,length=3) private String currency;
 @Column(name="destination_type",nullable=false,length=12) private String destinationType;
 @Column(name="account_name",nullable=false,length=120) private String accountName;
 @Column(name="phone_number",length=30) private String phoneNumber;
 @Column(name="bank_name",length=100) private String bankName;
 @Column(name="account_number",length=80) private String accountNumber;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private WithdrawalStatus status;
 @Column(name="created_at",nullable=false) private Instant createdAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="reviewed_by") private User reviewedBy;
 @Column(name="reviewed_at") private Instant reviewedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="completion_maker_user_id") private User completionMaker;
 @Column(name="completion_submitted_at") private Instant completionSubmittedAt;
 @Column(name="completion_decision",length=20) private String completionDecision;
 @Column(name="transfer_reference",length=120) private String transferReference;
 @Column(name="normalized_transfer_reference",length=120) private String normalizedTransferReference;
 @Column(name="transfer_provider_key",length=100) private String transferProviderKey;
 @Column(name="payment_evidence",length=1000) private String paymentEvidence;
 @Column(name="review_note",length=500) private String reviewNote;
 @Enumerated(EnumType.STRING) @Column(name="rejection_reason",length=64) private WithdrawalRejectionReason rejectionReason;
 @Enumerated(EnumType.STRING) @Column(name="approval_reason",length=64) private WithdrawalApprovalReason approvalReason;
 protected WithdrawalRequest() {}
 public static WithdrawalRequest create(User p,String op,BigDecimal amount,String currency,String type,String name,String phone,String bank,String account,Instant now){var r=new WithdrawalRequest();r.player=p;r.operationId=op;r.amount=amount;r.currency=currency;r.destinationType=type;r.accountName=name;r.phoneNumber=phone;r.bankName=bank;r.accountNumber=account;r.status=WithdrawalStatus.PENDING;r.createdAt=now;return r;}
 public void requestCompletion(User maker,String reference,String normalizedReference,String providerKey,String evidence,String note,WithdrawalApprovalReason reason,Instant now){status=WithdrawalStatus.COMPLETION_PENDING;completionMaker=maker;completionSubmittedAt=now;transferReference=reference;normalizedTransferReference=normalizedReference;transferProviderKey=providerKey;paymentEvidence=evidence;reviewNote=note;approvalReason=reason;}
 public void complete(User checker,String note,Instant now){status=WithdrawalStatus.COMPLETED;reviewedBy=checker;reviewedAt=now;completionDecision="APPROVED";reviewNote=note;}
 public void reject(User reviewer,WithdrawalRejectionReason reason,String note,Instant now){status=WithdrawalStatus.REJECTED;reviewedBy=reviewer;reviewedAt=now;if(completionMaker!=null)completionDecision="REJECTED";rejectionReason=reason;reviewNote=note;}
 public Long getId(){return id;} public User getPlayer(){return player;} public String getOperationId(){return operationId;} public BigDecimal getAmount(){return amount;} public String getCurrency(){return currency;} public String getDestinationType(){return destinationType;} public String getAccountName(){return accountName;} public String getPhoneNumber(){return phoneNumber;} public String getBankName(){return bankName;} public String getAccountNumber(){return accountNumber;} public WithdrawalStatus getStatus(){return status;} public Instant getCreatedAt(){return createdAt;} public User getReviewedBy(){return reviewedBy;} public Instant getReviewedAt(){return reviewedAt;} public User getCompletionMaker(){return completionMaker;} public Instant getCompletionSubmittedAt(){return completionSubmittedAt;} public String getCompletionDecision(){return completionDecision;} public String getTransferReference(){return transferReference;} public String getNormalizedTransferReference(){return normalizedTransferReference;} public String getTransferProviderKey(){return transferProviderKey;} public String getPaymentEvidence(){return paymentEvidence;} public String getReviewNote(){return reviewNote;} public WithdrawalRejectionReason getRejectionReason(){return rejectionReason;} public WithdrawalApprovalReason getApprovalReason(){return approvalReason;}
}
