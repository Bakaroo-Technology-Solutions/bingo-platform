import { expect, test } from '@playwright/test';

const email=process.env.BINGO_E2E_ADMIN_EMAIL??'';
const password=process.env.BINGO_E2E_ADMIN_PASSWORD??'';

test('Admin can filter failed notification deliveries and must provide an audited retry reason',async({page})=>{
  test.skip(!email||!password,'Disposable Admin E2E credentials are not configured.');
  let retryBody:unknown;
  await page.route('**/api/v1/admin/notifications/failed-deliveries**',route=>route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({content:[{
    deliveryId:501,notificationId:91,playerId:15,playerName:'Synthetic QA Player',eventType:'DEPOSIT_STATUS_UPDATED',channel:'PUSH',status:'FAILED',errorCode:'PROVIDER_ERROR',attempts:6,providerFailures:6,deferrals:0,lastAttempt:'2026-12-18T12:00:00Z',nextRetry:null
  }],page:0,size:25,totalElements:1,totalPages:1})}));
  await page.route('**/api/v1/admin/notifications/deliveries/501/retry',async route=>{
    retryBody=route.request().postDataJSON();
    await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({deliveryId:501,status:'RETRYING'})});
  });
  await page.goto('/login');
  await page.getByLabel('Email address').fill(email);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole('button',{name:'Sign in'}).click();
  await page.goto('/notifications/failed');
  await expect(page.getByText('Synthetic QA Player')).toBeVisible();
  await page.getByLabel('Search ID, player, event or channel').fill('DEPOSIT');
  await page.getByRole('button',{name:'Retry'}).click();
  const queue=page.getByRole('button',{name:'Queue retry'});
  await expect(queue).toBeDisabled();
  await page.getByLabel('Administrative retry reason').fill('Provider recovered; approved by operations');
  await queue.click();
  await expect.poll(()=>retryBody).toEqual({reason:'Provider recovered; approved by operations'});
});
