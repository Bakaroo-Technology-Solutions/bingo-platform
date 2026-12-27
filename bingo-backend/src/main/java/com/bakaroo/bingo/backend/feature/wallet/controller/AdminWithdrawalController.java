package com.bakaroo.bingo.backend.feature.wallet.controller;
import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.wallet.dto.*;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalStatus;
import com.bakaroo.bingo.backend.feature.wallet.service.WithdrawalService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable; import org.springframework.data.web.PageableDefault; import org.springframework.http.ResponseEntity; import org.springframework.security.access.prepost.PreAuthorize; import org.springframework.security.core.annotation.AuthenticationPrincipal; import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/admin/wallet/withdrawals") @PreAuthorize("denyAll()")
public class AdminWithdrawalController {
 private final WithdrawalService service; public AdminWithdrawalController(WithdrawalService service){this.service=service;}
 @GetMapping @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_VIEW')") public PageResponse<WithdrawalResponse> list(@RequestParam(required=false) String query,@RequestParam(required=false) WithdrawalStatus status,@PageableDefault(size=20) Pageable page){return PageResponse.from(service.search(query,status,page));}
 @GetMapping("/{id}") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_VIEW')") public WithdrawalResponse detail(@PathVariable Long id){return service.getAdminWithdrawal(id);}
 @GetMapping("/policy") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_POLICY_MANAGE')") public WalletWithdrawalPolicyResponse currentPolicy(){return service.currentPolicy();}
 @GetMapping("/policy/history") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_POLICY_MANAGE')") public PageResponse<WalletWithdrawalPolicyResponse> policyHistory(@RequestParam(required=false) String query,@RequestParam(required=false) Boolean enabled,@PageableDefault(size=20) Pageable page){return PageResponse.from(service.policyHistory(query,enabled,page));}
 @PostMapping("/policy") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_POLICY_MANAGE')") public ResponseEntity<WalletWithdrawalPolicyResponse> savePolicy(@AuthenticationPrincipal BingoUserPrincipal p,@Valid @RequestBody WalletWithdrawalPolicyRequest request,@RequestHeader("Idempotency-Key") String key){var r=service.savePolicy(p,request,key);return ResponseEntity.status(r.statusCode()).body(r.body());}
 @PutMapping("/policy/{policyId}/status") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_POLICY_MANAGE')") public ResponseEntity<WalletWithdrawalPolicyResponse> setPolicyStatus(@AuthenticationPrincipal BingoUserPrincipal p,@PathVariable Long policyId,@RequestBody WalletWithdrawalPolicyStatusRequest request,@RequestHeader("Idempotency-Key") String key){var r=service.setPolicyStatus(p,policyId,request.enabled(),key);return ResponseEntity.status(r.statusCode()).body(r.body());}
 @PostMapping("/{id}/completion") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_PREPARE')") public ResponseEntity<WithdrawalResponse> submitCompletion(@PathVariable Long id,@AuthenticationPrincipal BingoUserPrincipal p,@Valid @RequestBody WithdrawalReviewDto dto,@RequestHeader("Idempotency-Key") String key){IdempotentResult<WithdrawalResponse> r=service.submitCompletion(id,p,dto,key);return ResponseEntity.status(r.statusCode()).body(r.body());}
 @PostMapping("/{id}/complete") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_CONFIRM')") public ResponseEntity<WithdrawalResponse> complete(@PathVariable Long id,@AuthenticationPrincipal BingoUserPrincipal p,@RequestHeader("Idempotency-Key") String key){IdempotentResult<WithdrawalResponse> r=service.complete(id,p,key);return ResponseEntity.status(r.statusCode()).body(r.body());}
 @PostMapping("/{id}/reject") @PreAuthorize("hasAuthority('FINANCE_WITHDRAWAL_REJECT')") public ResponseEntity<WithdrawalResponse> reject(@PathVariable Long id,@AuthenticationPrincipal BingoUserPrincipal p,@Valid @RequestBody WithdrawalReviewDto dto,@RequestHeader("Idempotency-Key") String key){IdempotentResult<WithdrawalResponse> r=service.reject(id,p,dto,key);return ResponseEntity.status(r.statusCode()).body(r.body());}
}
