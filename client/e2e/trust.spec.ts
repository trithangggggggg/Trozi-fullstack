import { expect, test, type Page } from '@playwright/test';

const room = {
  id: 8, price: 3000000, area: 25, address: 'Cầu Giấy', roomName: 'Studio 8',
  status: 'DISPLAYING', landlordName: 'Chủ trọ', landlordId: 7, amenities: [], description: 'Cạnh trường',
  ratingAverage: 4.5, ratingCount: 2, latitude: 21.007, longitude: 105.844, maxCapacity: 2, images: [],
  ownerActivity: { responses: { hits: 3, total: 4 }, cancellations: { hits: 0, total: 4 }, refunds: { hits: 0, total: 0 } },
};
const suggestion = { ...room, id: 9, roomName: 'Studio 9', recommendationReasons: ['Cùng khu vực', 'Giá tương đương'] };

async function setup(page: Page, role = 'TENANT') {
  const user = { id: 42, role, fullName: 'An', email: 'test@example.org', ekycStatus: 'VERIFIED' };
  await page.addInitScript(data => {
    localStorage.setItem('accessToken', 'qa-test');
    localStorage.setItem('user', JSON.stringify(data));
    localStorage.setItem('trozi_onboarding_v2_' + data.role + '_' + data.id, 'done');
  }, user);
  const reviews = [true, false].map((verifiedStay, i) => ({
    id: i + 1, verifiedStay, rating: 5 - i, tenant: { fullName: 'Người thuê' }, createdAt: '2026-12-12',
    comment: i ? 'Nhận xét cũ' : 'Yên tĩnh', replyContent: i ? 'Cảm ơn' : '',
  }));
  let posted = false;
  await page.route('**/*', route => {
    const req = route.request();
    const url = new URL(req.url());
    const path = url.pathname.replace(/^\/api/, '');
    if (url.origin !== 'http://127.0.0.1:5196' || path.startsWith('/ws')) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();
    const reply = (json: unknown) => route.fulfill({ json });
    if (path === '/users/profile') return reply(user);
    if (path === '/rooms/8') return reply(room);
    if (path === '/rooms/my-listings') return reply({ content: [room], totalPages: 1 });
    if (path === '/reviews/eligible/8') return reply(posted ? [] : [155]);
    if (path === '/reviews/room/8') {
      if (req.method() === 'GET') return reply(reviews);
      posted = true;
      const next = { ...reviews[0], ...req.postDataJSON(), id: 3 };
      reviews.push(next);
      return reply(next);
    }
    if (path === '/reviews/1/reply') return reply({ ...reviews[0], ...req.postDataJSON() });
    if (path === '/public/rooms/8/similar') return reply({ content: [suggestion] });
    if (path === '/tenant/saved-searches') return reply([{ id: 2, name: 'Gần trường' }, { id: 1, name: 'Quận 1' }]);
    if (path === '/tenant/recommendations') return reply(url.searchParams.get('searchId') === '1'
      ? { content: [], source: 'Theo bộ lọc “Quận 1”' } : { content: [suggestion], source: 'Theo bộ lọc “Gần trường”' });
    if (path.endsWith('/reputation')) return reply({ score: 80, history: [], activity: room.ownerActivity });
    if (path === '/v1/contracts/tenant') return reply({ content: [true,false].map((reviewEligible,i) => ({
      id: 155 + i, roomId: 8, roomName: 'Studio ' + (i + 8), status: 'TERMINATED', reviewEligible,
      monthlyRent: 3000000, depositAmount: 0, startDate: '2026-01-01', endDate: '2026-02-01',
    })), totalPages: 1, totalElements: 2 });
    if (path.includes('my-requests')) return reply({ content: [], totalPages: 0, totalElements: 0 });
    return reply([]);
  });
}

test('trust phase · mobile review verification, activity rates and one explicit rating', async ({page}) => {
  await page.setViewportSize({ width: 360, height: 760 });
  await setup(page);
  await page.goto('/rooms/8');
  const activity = page.getByRole('region', { name: 'Hoạt động của chủ trọ' });
  await expect(activity).toContainText('75% (3/4)');
  await expect(activity).toContainText('0% (0/4)');
  await expect(activity).toContainText('Chưa có dữ liệu');
  await expect(page.getByText('Nhận xét cũ')).toBeVisible();
  await page.getByRole('checkbox', { name: /Chỉ xem đánh giá/ }).check();
  await expect(page.getByText('Nhận xét cũ')).toHaveCount(0);
  await expect(page.getByText('Đã xác minh thuê', { exact: true })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Phòng tương tự' })).toContainText('Giá tương đương');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBe(true);
  await page.getByRole('button', { name: 'Viết đánh giá' }).click();
  const submit = page.getByRole('button', { name: 'Đăng đánh giá' });
  await expect(submit).toBeDisabled();
  await page.getByRole('button', { name: '3 sao' }).click();
  await page.locator('#review-content').fill('Phòng nhiều ánh sáng');
  const request = page.waitForRequest(r => r.method() === 'POST' && r.url().endsWith('/reviews/room/8'));
  await submit.click();
  expect((await request).postDataJSON()).toEqual({ rating: 3, comment: 'Phòng nhiều ánh sáng', contractId: 155 });
  await expect(page.getByText('Phòng nhiều ánh sáng')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Viết đánh giá' })).toHaveCount(0);
});

test('trust phase · dashboard changes saved filter and never substitutes unrelated listings', async ({page}) => {
  await page.setViewportSize({ width: 360, height: 760 });
  await setup(page);
  await page.goto('/tenant/dashboard');
  const list = page.getByRole('region', { name: 'Gợi ý phòng trọ cho bạn' });
  await expect(list).toContainText('Cùng khu vực');
  await expect(list.getByRole('link', { name: /Studio 9/ })).toHaveAttribute('href', '/rooms/9');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBe(true);
  await list.getByLabel('Bộ lọc gợi ý').selectOption('1');
  await expect(list).toContainText('Chưa có phòng trống phù hợp');
  await expect(list.getByText('Studio 9')).toHaveCount(0);
});

test('trust phase · owner reply shows once and is no longer editable', async ({page}) => {
  await setup(page, 'LANDLORD');
  await page.goto('/landlord/reviews');
  await page.getByRole('button', { name: /Studio 8/ }).click();
  await expect(page.getByText('Đã xác minh thuê')).toBeVisible();
  const input = page.getByLabel('Trả lời công khai');
  await input.fill('Cảm ơn bạn đã góp ý');
  await page.locator('form.review-reply button[type=submit]').click();
  await expect(page.getByText('Cảm ơn bạn đã góp ý')).toBeVisible();
  await expect(input).toHaveCount(0);
});

test('trust phase · contract actions respect the server eligibility flag', async ({page}) => {
  await setup(page);
  await page.goto('/tenant/contracts');
  await expect(page.getByRole('button', { name: /đánh giá/i })).toHaveCount(1);
  await page.getByRole('button', { name: /đánh giá/i }).click();
  await expect(page.getByText('Hợp đồng #155', { exact: true })).toBeVisible();
});
