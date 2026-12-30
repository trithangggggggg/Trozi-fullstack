import { expect, test, type Page } from '@playwright/test';

const contract = {
  id: 7, roomId: 8, roomName: 'Studio 505', roomAddress: 'Hà Nội',
  landlordName: 'Minh', tenantName: 'Hà', landlordId: 42, tenantId: 43,
  status: 'ACTIVE', startDate: '2026-01-01', endDate: '2026-12-31',
  heldDepositAmount: 3000000, depositAmount: 3000000, monthlyRent: 3000000,
  depositCustodyStatus: 'HELD_BY_PLATFORM',
};
const returned = { status: 'TERMINATED', returnedOn: '2026-12-20' };
const proposal = { ...returned, settlementDeductionAmount: 150000, settlementRefundAmount: 2850000,
  settlementReason: 'Sửa cửa', depositCustodyStatus: 'SETTLEMENT_PROPOSED' };

async function setup(page: Page, role: 'landlord' | 'tenant' | 'admin', changes = {}, entries: object[] = []) {
  const user = { id: role === 'landlord' ? 42 : role === 'tenant' ? 43 : 44, role: role.toUpperCase(),
    fullName: 'Test', email: 'test@example.org', ekycStatus: 'VERIFIED' };
  const row = { ...contract, ...changes };
  await page.addInitScript(data => {
    localStorage.setItem('accessToken', 'test-session');
    localStorage.setItem('user', JSON.stringify(data));
    localStorage.setItem('trozi_onboarding_v2_' + data.role + '_' + data.id, 'done');
  }, user);
  await page.route('**/api/**', route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/users/profile') return route.fulfill({ json: user });
    if (path === '/api/v1/contracts/' + role)
      return route.fulfill({ json: { content: [row], totalPages: 1, totalElements: 1 } });
    if (path === '/api/admin/wallet') return route.fulfill({ json: { history: { content: [], totalPages: 1 },
      heldDeposits: [{ ...row, contractId: row.id, contractStatus: row.status }] } });
    if (path === '/api/v1/contracts/7/lease') return route.fulfill({ json: {
      entries, today: '2026-12-20', firstSettled: true, unpaid: 0, pending: 0, electricity: 20, water: 3,
    } });
    return route.fulfill({ json: [] });
  });
  await page.goto('/' + role + (role === 'admin' ? '/wallet' : '/contracts'));
}
function write(page: Page, path: string) {
  return page.waitForRequest(r => ['POST', 'PUT'].includes(r.method()) && r.url().endsWith(path));
}
test('contract search includes the last partial page after 1000 contracts', async ({ page }) => {
  await setup(page, 'tenant');
  await page.route('**/api/v1/contracts/tenant?*', route => {
    const params = new URL(route.request().url()).searchParams;
    const size = Number(params.get('size'));
    const offset = Number(params.get('page')) * size;
    const content = Array.from({ length: Math.min(size, 1001 - offset) }, (_, n) => ({
      ...contract, id: 1 + offset + n, roomName: 'Phòng số ' + (1 + offset + n),
    }));
    return route.fulfill({ json: { content, totalElements: 1001, totalPages: Math.ceil(1001 / size) } });
  });
  await page.reload();
  await page.getByPlaceholder(/Tìm theo chủ trọ/).fill('Phòng số 1001');
  await expect(page.locator('strong').filter({ hasText: 'Phòng số 1001' }).first()).toBeVisible();
});

test('lease cycle · tenant requests an extension on a phone', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await setup(page, 'tenant');
  await page.getByRole('button', { name: 'Gia hạn / Bàn giao' }).click();
  const dialog = page.getByRole('dialog', { name: 'Hồ sơ thuê phòng' });
  await expect(dialog.getByText('Lập biên bản nhận phòng')).toHaveCount(0);
  await dialog.getByRole('button', { name: 'Gia hạn', exact: true }).click();
  await dialog.getByLabel('Gia hạn đến ngày').fill('2027-06-30');
  expect(await dialog.evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBeTruthy();
  const request = write(page, '/7/lease');
  await dialog.getByRole('button', { name: 'Gửi đề xuất' }).click();
  expect((await request).postDataJSON()).toMatchObject({ kind: 'RENEW', effectiveDate: '2027-06-30' });
  await expect(dialog).toHaveCount(0);
});

test('lease cycle · an agreed return date can be cancelled by mutual consent', async ({ page }) => {
  await setup(page, 'landlord', { agreedMoveOut: '2026-12-29' });
  await page.getByRole('button', { name: 'Gia hạn / Bàn giao' }).click();
  const dialog = page.getByRole('dialog', { name: 'Hồ sơ thuê phòng' });
  await expect(dialog.getByRole('button', { name: 'Gia hạn', exact: true })).toHaveCount(0);
  await dialog.getByRole('button', { name: 'Hủy lịch trả phòng' }).click();
  await expect(dialog.getByText(/Đề nghị hủy lịch trả ngày 29/)).toBeVisible();
  const request = write(page, '/7/lease');
  await dialog.getByRole('button', { name: 'Gửi đề xuất' }).click();
  expect((await request).postDataJSON()).toMatchObject({ kind: 'CANCEL_NOTICE', effectiveDate: '2026-12-29' });
});

test('lease cycle · landlord records move-out and uploads private photos', async ({ page }) => {
  await setup(page, 'landlord');
  await expect(page.getByRole('button', { name: /Thanh lý.*cọc/ })).toHaveCount(0);
  await page.getByRole('button', { name: 'Gia hạn / Bàn giao' }).click();
  await page.getByRole('button', { name: 'Lập biên bản trả phòng' }).click();
  await page.getByLabel('Điện (kWh)').fill('42.3');
  await page.getByLabel('Nước (m³)').fill('5');
  await page.getByLabel('Số chìa khóa').fill('0');
  await page.getByLabel('Tài sản bàn giao').fill('Tủ, giường');
  await page.getByLabel('Tình trạng phòng').fill('Sạch sẽ');
  const buffer = await page.locator('.lease-dialog').screenshot();
  await page.getByLabel(/Ảnh hiện trạng/).setInputFiles({ name: 'room.png', mimeType: 'image/png', buffer });
  const request = write(page, '/7/lease');
  await page.getByRole('button', { name: 'Gửi đề xuất' }).click();
  expect((await request).postDataJSON()).toMatchObject({ kind: 'MOVE_OUT', electricity: 42.3, water: 5,
    keyCount: 0, effectiveDate: '2026-12-20', inventory: 'Tủ, giường', photos: [expect.stringMatching(/^\/9j/)] });
});

test('lease cycle · tenant reviews the actual handover before confirming', async ({ page }) => {
  await setup(page, 'tenant', { pendingLeaseAction: 'MOVE_OUT' }, [{
    id: 28, kind: 'MOVE_OUT', byOwner: true, state: 'PENDING', createdAt: '2026-12-20T08:00:00Z',
    effectiveDate: '2026-12-20', inventory: 'Tủ, giường', keyCount: 0, electricity: 42.3, water: 5,
  }]);
  await page.getByRole('button', { name: /Biên bản trả phòng.*Chờ phản hồi/ }).click();
  await expect(page.getByText('Tài sản · Tủ, giường')).toBeVisible();
  await page.getByRole('button', { name: 'Đồng ý', exact: true }).click();
  const request = write(page, '/7/lease/28');
  await page.locator('.lease-dialog').getByRole('button', { name: 'Xác nhận' }).click();
  expect((await request).postDataJSON()).toMatchObject({ state: 'ACCEPTED' });
});

test('lease cycle · deposit deduction needs a reason and previews the refund', async ({ page }) => {
  await setup(page, 'landlord', returned);
  await page.getByRole('button', { name: /Thanh lý.*cọc/ }).click();
  await page.locator('#swal-deduction').fill('150000');
  await expect(page.locator('.swal2-popup')).toContainText('2.850.000');
  await page.locator('.swal2-confirm').click();
  await expect(page.locator('.swal2-validation-message')).toBeVisible();
  await page.locator('#swal-reason').fill('Sửa cửa');
  const request = write(page, '/7/deposit/propose-settlement');
  await page.locator('.swal2-confirm').click();
  expect((await request).postDataJSON()).toEqual({ deductionAmount: 150000, reason: 'Sửa cửa' });
});

test('lease cycle · tenant can confirm a deduction after return', async ({ page }) => {
  await setup(page, 'tenant', proposal);
  await page.getByRole('button', { name: 'Đồng ý hoàn cọc' }).click();
  const request = write(page, '/7/deposit/tenant-confirm');
  await page.locator('.swal2-confirm').click();
  await request;
});

test('lease cycle · admin records a transfer without changing the agreed amount', async ({ page }) => {
  await setup(page, 'admin', { ...proposal, depositCustodyStatus: 'READY_TO_RELEASE' });
  await page.getByRole('button', { name: /Cọc hợp đồng đang giữ/ }).click();
  await page.getByRole('button', { name: 'Xác nhận hoàn cọc' }).click();
  await expect(page.locator('#adm-ded')).toHaveAttribute('readonly', '');
  await page.locator('.swal2-confirm').click();
  await expect(page.locator('.swal2-validation-message')).toBeVisible();
  await page.locator('#adm-reference').fill('PAY-77');
  const request = write(page, '/7/deposit/release');
  await page.locator('.swal2-confirm').click();
  expect((await request).postDataJSON()).toMatchObject({ deductionAmount: 150000, reference: 'PAY-77' });
});

test('lease cycle · returned room preserves unpaid bills without edit or delete actions', async ({ page }) => {
  await setup(page, 'landlord', returned);
  await page.route('**/api/v1/invoices/landlord?*', route => route.fulfill({ json: {
    content: [{ id: 55, contractId: 7, roomName: 'Studio 505', tenantName: 'Hà', year: 2026, month: 12,
      returnedOn: returned.returnedOn, status: 'OVERDUE', paymentRecipient: 'LANDLORD',
      roomFee: 3000000, totalAmount: 3000000, electricityIndex: 0, waterIndex: 0,
      serviceFee: 0, internetFee: 0, depositFee: 0, additionalFee: 0 }],
    totalElements: 1, totalPages: 1,
  } }));
  await page.goto('/landlord/invoices');
  await expect(page.getByRole('button', { name: 'Chi tiết', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: /^(Sửa|Xóa)$/ })).toHaveCount(0);
});
