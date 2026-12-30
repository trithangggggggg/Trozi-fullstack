import { expect, test, type Page } from '@playwright/test';

const invoice = {
  id: 55, contractId: 15, tenantId: 7, tenantName: 'Minh Anh', roomName: 'Studio 505',
  year: 2026, month: 12, version: 4, status: 'OVERDUE', paymentRecipient: 'LANDLORD',
  roomFee: 3000000, totalAmount: 3000000, electricityIndex: 0, waterIndex: 0,
  serviceFee: 0, internetFee: 0, depositFee: 0, additionalFee: 0,
};

async function setup(page: Page, role: 'landlord' | 'tenant') {
  const user = { id: 42, role: role.toUpperCase(), fullName: 'Test', email: 'test@example.org', ekycStatus: 'VERIFIED' };
  await page.addInitScript(data => {
    localStorage.setItem('accessToken', 'test-session');
    localStorage.setItem('user', JSON.stringify(data));
    localStorage.setItem('trozi_onboarding_v2_' + data.role + '_' + data.id, 'done');
  }, user);
  await page.route('**/api/**', route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/users/profile') return route.fulfill({ json: user });
    if (url.pathname === '/api/v1/invoices/' + role) {
      const empty = url.searchParams.get('search') === 'unmatched';
      return route.fulfill({ json: {
        content: empty ? [] : [invoice], totalPages: empty ? 0 : 101, totalElements: empty ? 0 : 1001,
      } });
    }
    return route.fulfill({ json: [] });
  });
  await page.goto('/' + role + '/invoices');
}

test('invoice edit preserves zero fees and passes the original version', async ({ page }) => {
  await setup(page, 'landlord');
  await page.getByRole('button', { name: 'Sửa', exact: true }).click();
  const form = page.locator('.contract-modal-body');
  await expect(form.getByPlaceholder('Ví dụ: 100000')).toHaveValue('0');
  await expect(form.getByPlaceholder('Ví dụ: 50000')).toHaveValue('0');
  await form.getByPlaceholder('Ví dụ: 150').fill('14');
  const saved = page.waitForRequest(r => r.method() === 'PUT' && r.url().endsWith('/invoices/landlord/55'));
  await form.getByRole('button', { name: 'Lưu thay đổi' }).click();
  expect((await saved).postDataJSON()).toMatchObject({ electricityIndex: 14, internetFee: 0, serviceFee: 0, version: 4 });
});

test('invoice form searches past ten contracts and distinguishes blank from zero', async ({ page }) => {
  await setup(page, 'landlord');
  await page.route('**/api/v1/invoices/landlord/contracts', route => route.fulfill({ json:
    Array.from({length: 15}, (_, i) => ({
      id: i+1, roomName: 'Studio ' + (i+1), tenantName: 'Test', internetPrice: 100000,
      cleaningFee: 50000, headcount: 2, startDate: '2026-01-01', endDate: '2029-01-01',
    })),
  }));
  await page.getByRole('button', { name: /Chốt điện nước tháng này/ }).click();
  const form = page.locator('.contract-modal-body');
  await form.getByPlaceholder(/Tìm mã hợp đồng/).fill('Studio 15');
  await form.getByLabel('Chọn hợp đồng cần chốt').selectOption('15');
  await expect(form.getByPlaceholder('Ví dụ: 50000')).toHaveValue('100000');
  await form.getByPlaceholder('Ví dụ: 50000').fill('');
  await form.getByPlaceholder('Ví dụ: 100000').fill('0');
  const saved = page.waitForRequest(r => r.method() === 'POST' && r.url().endsWith('/invoices/landlord'));
  await form.getByRole('button', { name: 'Xác nhận tạo Hóa Đơn' }).click();
  expect((await saved).postDataJSON()).toMatchObject({ contractId: '15', internetFee: 0, serviceFee: null });
});

for (const role of ['tenant', 'landlord'] as const) {
  test('invoice pagination and empty search for ' + role, async ({ page }) => {
    await setup(page, role);
    const next = page.waitForRequest(r => r.url().includes('/invoices/' + role + '?page=1&size=10'));
    await page.getByRole('button', { name: role === 'tenant' ? 'Sau' : 'Trang tiếp', exact: true }).click();
    await next;
    await expect(page.getByText('Trang 2 / 101')).toBeVisible();
    const search = page.getByPlaceholder(/Tìm theo (tên phòng|khách)/);
    const filtered = page.waitForRequest(r => r.url().includes('?page=0&size=10&search=unmatched'));
    await search.fill('unmatched');
    await filtered;
    await expect(page.getByRole('heading', { name: /Không tìm thấy/ })).toBeVisible();
    await search.fill('');
    await expect(page.getByText('Trang 1 / 101')).toBeVisible();
  });
}

test('tenant confirmation includes the version of the reviewed invoice', async ({ page }) => {
  await setup(page, 'tenant');
  await page.getByRole('button', { name: 'Tôi đã chuyển khoản' }).click();
  const report = page.waitForRequest(r => r.method() === 'PUT' && r.url().includes('/55/tenant-confirm'));
  await page.getByRole('button', { name: 'Đã chuyển khoản', exact: true }).click();
  expect(new URL((await report).url()).searchParams.get('version')).toBe('4');
});

test('handover locks readings only for a matching start, including zero', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 780 });
  await setup(page, 'landlord');
  await page.route('**/api/v1/invoices/landlord/meters?*', route => route.fulfill({ json:
    meterRows.slice(0, 2).map((row, i) => ({
      ...row, previous: null, startsAtHandover: i === 0,
      handover: { date: '2026-01-01', electricity: 1000, water: 0 },
    })),
  }));
  await page.getByRole('button', { name: /Điện nước & chốt/ }).click();
  const first = page.getByRole('article', { name: 'Studio 1' });
  await expect(first).toContainText('Đã lấy chỉ số nhận phòng');
  await expect(first.getByLabel('Điện đầu kỳ')).toHaveValue('1000');
  await expect(first.getByLabel('Nước đầu kỳ')).toHaveValue('0');
  await expect(first.getByLabel('Điện đầu kỳ')).not.toBeEditable();
  await expect(first.getByLabel('Nước đầu kỳ')).not.toBeEditable();
  const later = page.getByRole('article', { name: 'Studio 2' });
  await expect(later.getByLabel('Điện đầu kỳ')).toBeEditable();
  await expect(later.getByLabel('Điện đầu kỳ')).toHaveValue('');
});

const meterRows = [1,2,3].map(id => ({
  contract: { id, roomName: 'Studio ' + id, tenantName: 'Khách ' + id, headcount: 1, internetPrice: 50000, cleaningFee: 0, electricityPrice: 3500, waterPrice: 25000 },
  invoiceId: id === 3 ? 57 : null, previousElectricity: 10, previousWater: 1,
  previous: id === 1 ? { electricityStart: 90, electricityEnd: 100, waterStart: 9, waterEnd: 10 } : null,
}));
for (const width of [1366, 360]) {
  test('invoice meter batch validates, previews and confirms once at ' + width, async ({ page }) => {
    await page.setViewportSize({ width, height: 780 });
    await setup(page, 'landlord');
    let posted = 0;
    await page.route('**/api/v1/invoices/landlord/meters?*', route => route.fulfill({ json:
      posted ? meterRows.map(r => ({ ...r, invoiceId: 54 + r.contract.id })) : meterRows,
    }));
    await page.route('**/api/v1/invoices/landlord/batch/preview', route => {
      const { items } = route.request().postDataJSON();
      return route.fulfill({ json: items.map((i: {contractId: number, readings: object}) => ({
        contractId: i.contractId, tenantName: 'Khách ' + i.contractId, roomName: 'Studio ' + i.contractId,
        readings: i.readings, electricity: 20, water: 1, electricityFee: 70000, waterFee: 25000,
        internetFee: 0, serviceFee: 0, additionalFee: 0, rent: 3000000, total: 3095000,
        start: '2026-12-01', end: '2026-12-31', dueDate: '2027-01-05',
      })) });
    });
    await page.route('**/api/v1/invoices/landlord/batch', route => {
      posted++;
      return route.fulfill({ json: [55,56] });
    });
    await page.getByRole('button', { name: /Điện nước & chốt/ }).click();
    const first = page.getByRole('article', { name: 'Studio 1' });
    const second = page.getByRole('article', { name: 'Studio 2' });
    await expect(first).toContainText('3.500 đ/kWh');
    await expect(first.getByLabel('Điện đầu kỳ')).toHaveValue('100');
    await expect(first.getByLabel('Điện đầu kỳ')).not.toBeEditable();
    await expect(page.getByRole('article', { name: 'Studio 3' }).getByRole('checkbox')).toHaveCount(0);
    await page.getByLabel(/Chọn tất cả phòng chưa chốt/).check();
    const preview = page.getByRole('button', { name: 'Xem trước hóa đơn' });
    await first.getByLabel('Điện cuối kỳ').fill('99');
    await expect(first).toContainText('Số cuối nhỏ hơn số đầu');
    await expect(preview).toBeDisabled();
    await first.getByLabel('Điện cuối kỳ').fill('120');
    await first.getByLabel('Nước cuối kỳ').fill('11');
    await expect(first).toContainText('Tăng hơn 50%');
    await second.getByLabel('Điện đầu kỳ').fill('5');
    await second.getByLabel('Điện cuối kỳ').fill('25');
    await second.getByLabel('Nước đầu kỳ').fill('2');
    await second.getByLabel('Nước cuối kỳ').fill('3');
    for (const card of [first, second]) {
      await card.locator('summary').click();
      await card.getByLabel('Internet (đ)').fill('0');
    }
    const sheet = page.locator('.billing-panel:visible');
    expect(await sheet.evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBeTruthy();
    const sent = page.waitForRequest(r => r.url().endsWith('/batch/preview'));
    await preview.click();
    const items = (await sent).postDataJSON().items;
    expect(items.map((i: {contractId: number}) => i.contractId)).toEqual([1,2]);
    expect(items[0]).toMatchObject({ readings: { electricityStart: 100, waterEnd: 11 }, internetFee: 0, serviceFee: null });
    await expect(sheet).toContainText('6.190.000');
    expect(posted).toBe(0);
    await page.getByRole('button', { name: 'Sửa chỉ số' }).click();
    await expect(second.getByLabel('Nước cuối kỳ')).toHaveValue('3');
    await preview.click();
    const issue = page.waitForRequest(r => r.url().endsWith('/batch'));
    await page.getByRole('button', { name: 'Chốt 2 hóa đơn' }).click();
    expect((await issue).postDataJSON().reviewed).toHaveLength(2);
    await expect(page.getByText('Đã lập #55')).toBeVisible();
    expect(posted).toBe(1);
  });
}

test('invoice receivables group contracts, separate reported transfers and filter', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 760 });
  await setup(page, 'landlord');
  const common = { contractId: 7, roomName: 'Studio 1', tenantName: 'Minh Anh', year: 2026 };
  let paid = false;
  await page.route('**/api/v1/invoices/landlord/receivables', route => route.fulfill({ json: {
    today: '2026-12-10', items: [
      { ...common, id: 22, month: 10, dueDate: '2026-11-05', status: 'OVERDUE', totalAmount: 3200000 },
      ...paid ? [] : [{ ...common, id: 23, month: 11, dueDate: '2026-12-05', status: 'PENDING_CONFIRM', totalAmount: 2800000 }],
      { ...common, id: 24, contractId: 8, roomName: 'Studio 2', month: 12, dueDate: '2027-01-05', status: 'UNPAID', totalAmount: 3000000 },
    ],
  } }));
  await page.route('**/api/v1/invoices/23/pay', route => { paid = true; return route.fulfill({ status: 204 }); });
  await page.getByRole('button', { name: 'Công nợ' }).click();
  const totals = page.locator('.billing-totals');
  await expect(totals).toContainText('6.200.000');
  await expect(totals).toContainText('2.800.000');
  await expect(page.locator('.billing-card')).toHaveCount(2);
  await page.getByPlaceholder('Tìm phòng, khách hoặc mã hợp đồng').fill('Studio 1');
  await expect(totals).toContainText('3.200.000');
  await expect(page.getByText('Quá hạn 35 ngày')).toBeVisible();
  await page.getByLabel('Lọc công nợ').selectOption('pending');
  await expect(page.locator('.billing-line')).toHaveCount(1);
  await page.getByRole('button', { name: 'Xác nhận tiền' }).click();
  await page.getByRole('button', { name: 'Đã nhận tiền' }).click();
  await expect(page.getByText('Không có khoản nào khớp bộ lọc.')).toBeVisible();
  await expect(totals).not.toContainText('2.800.000');
});

const measured = {
  ...invoice, electricityIndex: 20, waterIndex: 1, electricityFee: 70000, waterFee: 25000,
  totalAmount: 3095000, readings: { electricityStart: 100, electricityEnd: 120, waterStart: 10, waterEnd: 11 },
};
test('invoice details expose both meter readings to the tenant', async ({page}) => {
  await setup(page, 'tenant');
  await page.route('**/api/v1/invoices/55', r => r.fulfill({json: measured}));
  await page.getByRole('button', {name: 'Chi tiết', exact: true}).first().click();
  const charges = page.locator('.invoice-charges-table');
  await expect(charges).toContainText('100 → 120 · 20 kWh');
  await expect(charges).toContainText('10 → 11 · 1 m³');
});
test('invoice shows the original issued date alongside the renewed period', async ({page}) => {
  await setup(page, 'tenant');
  await page.route('**/api/v1/invoices/55', r => r.fulfill({json: {
    ...measured, status: 'PAID', billingStartDate: '2026-12-01',
    billingEndDate: '2026-12-31', issuedBillingEndDate: '2026-12-15',
  }}));
  await page.getByRole('button', {name: 'Chi tiết', exact: true}).first().click();
  await expect(page.getByText('01/12/2026 → 31/12/2026')).toBeVisible();
  await expect(page.getByText(/Hóa đơn gốc đến 15\/12\/2026/)).toBeVisible();
});

test('invoice editing retains the meter history and fixes the billing period', async ({page}) => {
  await setup(page, 'landlord');
  await page.route('**/api/v1/invoices/landlord?*', r => r.fulfill({json: {content: [measured], totalPages: 1}}));
  await page.reload();
  await page.getByRole('button', {name: 'Sửa', exact: true}).click();
  const form = page.locator('.contract-modal-body');
  await expect(form.locator('input[max="12"]')).toBeDisabled();
  await form.getByLabel('Nước cuối kỳ').fill('12.5');
  const sent = page.waitForRequest(r => r.method() === 'PUT' && r.url().endsWith('/invoices/landlord/55'));
  await form.getByRole('button', {name: 'Lưu thay đổi'}).click();
  expect((await sent).postDataJSON()).toMatchObject({
    electricityIndex: null, waterIndex: null, readings: {...measured.readings, waterEnd: 12.5},
  });
});
