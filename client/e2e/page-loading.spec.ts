import { expect, test, type Page } from '@playwright/test';

async function publicPage(page: Page, baseURL: string) {
  const requests: string[] = [];
  const errors: string[] = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', route => {
    const { origin, pathname } = new URL(route.request().url());
    if (origin !== baseURL) return route.abort();
    requests.push(pathname);
    if (pathname === '/api/public/homepage-config') {
      return route.fulfill({ json: { hero: { photos: ['/home/sunlit-room.jpg', '/home/tenant.jpg'] },
        audience: { enabled: false } } });
    }
    if (pathname === '/api/rooms') {
      return route.fulfill({ json: { content: [], totalPages: 0, totalElements: 0, last: true } });
    }
    if (pathname.startsWith('/api/')) return route.fulfill({ json: [] });
    return route.continue();
  });
  return { requests, errors };
}

test('guest landing loads the first scene alone and respects pause', async ({ page, baseURL }) => {
  const { requests, errors } = await publicPage(page, baseURL!);
  await page.clock.install();
  await page.goto('/');
  const hero = page.locator('.hero-scenes');
  await expect(page.locator('.audience-grid')).toHaveCount(0);
  await expect(hero.locator('img.visible')).toHaveAttribute('src', '/home/sunlit-room.jpg');
  await expect(hero.locator('img')).toHaveCount(1);
  expect(requests.some(path => /chatConnection|ChatWidget|PortalLayout|sockjs-client|favico\.js/.test(path))).toBe(false);
  await page.getByRole('button', { name: 'Tạm dừng ảnh nền' }).click();
  await page.clock.fastForward(12000);
  await expect(hero.locator('img')).toHaveCount(1);
  await page.getByRole('button', { name: 'Phát ảnh nền' }).click();
  await page.clock.fastForward(5500);
  await expect(hero.locator('img')).toHaveCount(2);
  await page.clock.fastForward(4000);
  await expect(hero.locator('img.visible')).toHaveAttribute('src', '/home/tenant.jpg');
  expect(errors).toEqual([]);
});

test('old homepage copy and banner display the Trozi brand', async ({ page, baseURL }) => {
  const { errors } = await publicPage(page, baseURL!);
  await page.route('**/api/public/homepage-config', route => route.fulfill({ json: {
    verifyService: { badge: 'Dịch vụ độc quyền RoomMatch', cta: 'Nhờ Roommatch đi kiểm chứng' },
    mobile: { title: 'Trải nghiệm ROOMMATCH\nmọi lúc, mọi nơi', image: '/home/mobile.jpg' },
    faqs: { items: [{ question: 'Liên hệ RoomMatch.', answer: 'https://roommatch.example/help' }] },
  } }));
  await page.goto('/');
  await expect(page.locator('.verify-service-badge')).toHaveText('Dịch vụ độc quyền Trozi');
  await expect(page.getByRole('button', { name: 'Nhờ Trozi đi kiểm chứng' })).toBeVisible();
  await expect(page.locator('.mobile-banner h2')).toHaveText('Trải nghiệm Trozi mọi lúc, mọi nơi');
  await expect(page.locator('.mobile-banner img')).toHaveAttribute('src', '/home/mobile.jpg?v=trozi');
  await page.getByText('Liên hệ Trozi.').click();
  await expect(page.getByText('https://roommatch.example/help')).toBeVisible();
  expect(errors).toEqual([]);
});

test('home fox follows the pointer and reacts without submitting search', async ({ page, baseURL }) => {
  const { requests, errors } = await publicPage(page, baseURL!);
  await page.setViewportSize({ width: 1280, height: 800 });
  await page.goto('/');
  const fox = page.locator('.page-mascot');
  await expect(fox).toBeVisible();
  const layers = fox.locator('span > span');
  const box = await fox.boundingBox();
  const centerY = box!.y + box!.height / 2;
  await page.mouse.move(10, centerY);
  await expect(layers.first()).toHaveCSS('background-position', '0% 50%');
  await page.mouse.move(1260, centerY);
  await expect(layers.first()).toHaveCSS('background-position', '100% 50%');
  await fox.click();
  await expect(layers.last()).toHaveCSS('opacity', '1');
  await expect(layers.last()).toHaveCSS('opacity', '0');
  await expect(page).toHaveURL('/');
  expect(requests).toEqual(expect.arrayContaining(['/mascots/fox-directions.webp', '/mascots/fox-reactions.webp']));
  expect(errors).toEqual([]);
});

test('guests can play with the fox without loading or saving preferences', async ({ page, baseURL }) => {
  const { requests, errors } = await publicPage(page, baseURL!);
  await page.goto('/');
  const fox = page.locator('.page-mascot');
  await fox.click();
  await expect(page.getByRole('group', { name: 'Cáo Trozi' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Xanh ngọc' })).toHaveCount(0);
  await fox.press('ArrowLeft');
  await expect(page.locator('.fox-actor.floating')).toBeVisible();
  await page.reload();
  await expect(fox).toBeVisible();
  await expect(page.locator('.fox-actor.floating')).toHaveCount(0);
  expect(await page.evaluate(() => localStorage.getItem('trozi.home.fox'))).toBeNull();
  expect(requests.some(path => path.startsWith('/api/me/mascot'))).toBe(false);
  expect(errors).toEqual([]);
});

test('members choose a coat only in settings and can save and reset the position', async ({ page, baseURL }) => {
  const { errors } = await publicPage(page, baseURL!);
  const user = { id: 42, role: 'TENANT', fullName: 'Linh', email: 'linh@example.com', ekycStatus: 'VERIFIED' };
  await page.addInitScript(() => {
    localStorage.setItem('accessToken', 'test-session');
    localStorage.setItem('trozi_onboarding_v2_TENANT_42', 'done');
  });
  await page.route('**/api/users/profile', route => route.fulfill({ json: user }));
  let color = 'mint';
  let position = null as { x: number; y: number } | null;
  await page.route('**/api/me/mascot**', route => {
    const request = route.request();
    if (request.method() === 'PUT' && request.url().endsWith('/color')) color = request.postDataJSON().color;
    if (request.method() === 'PUT' && request.url().endsWith('/position')) position = request.postDataJSON();
    if (request.method() === 'DELETE') position = null;
    return route.fulfill({ json: { color, position } });
  });
  await page.setViewportSize({ width: 390, height: 840 });
  await page.goto('/tenant/profile');
  await page.getByRole('button', { name: 'Linh vật', exact: true }).click();
  await expect(page.getByRole('radio', { name: 'Xanh ngọc' })).toBeChecked();
  await page.getByText('Tím oải hương', { exact: true }).click();
  expect(color).toBe('mint');
  await page.getByRole('button', { name: 'Lưu màu linh vật' }).click();
  await expect.poll(() => color).toBe('lavender');
  await page.setViewportSize({ width: 1280, height: 800 });
  await page.goto('/');
  await expect(page.locator('#trozi-coat feFlood')).toHaveAttribute('flood-color', '#a184ee');
  const fox = page.getByRole('button', { name: 'Trò chuyện với cáo Trozi' });
  const speech = page.getByRole('group', { name: 'Cáo Trozi' });
  await fox.click();
  await expect(speech).toContainText('Hôm nay');
  await expect(speech.getByRole('button', { name: 'Xanh ngọc' })).toHaveCount(0);
  await speech.getByRole('button', { name: 'Nói tiếp' }).click();
  await expect(speech).toContainText('gần trường');
  await page.keyboard.press('Escape');
  await expect(speech).toBeHidden();
  const initial = (await fox.boundingBox())!;
  await page.mouse.move(initial.x + initial.width / 2, initial.y + initial.height / 2);
  await page.mouse.down();
  await page.mouse.move(20, 780, { steps: 8 });
  await page.mouse.up();
  await expect(speech).toBeHidden();
  await expect(page.locator('.fox-actor.floating')).toBeVisible();
  await expect.poll(() => position).not.toBeNull();
  await page.reload();
  await expect(page.locator('.fox-actor.floating')).toBeVisible();
  await fox.click();
  await expect(page.locator('#trozi-coat feFlood')).toHaveAttribute('flood-color', '#a184ee');
  const saved = (await fox.boundingBox())!;
  expect(saved.x).toBeLessThan(16);
  expect(saved.y + saved.height).toBeLessThanOrEqual(800);
  await speech.getByRole('button', { name: 'Đưa cáo về chỗ cũ' }).click();
  await expect.poll(() => position).toBeNull();
  await expect(page.locator('.fox-actor.floating')).toHaveCount(0);
  expect((await fox.boundingBox())!.x).toBeCloseTo(initial.x, 0);
  expect(errors).toEqual([]);
});

test.describe('touchscreen home', () => {
  test.use({ hasTouch: true, viewport: { width: 320, height: 700 } });

  test('dragging by touch does not open the bubble or scroll the page', async ({ page, baseURL }) => {
    const { errors } = await publicPage(page, baseURL!);
    await page.goto('/');
    const fox = page.locator('.page-mascot');
    await expect(fox).toBeVisible();
    const box = (await fox.boundingBox())!;
    const session = await page.context().newCDPSession(page);
    await session.send('Input.dispatchTouchEvent', { type: 'touchStart',
      touchPoints: [{ x: box.x + box.width / 2, y: box.y + box.height / 2 }] });
    await session.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: 60, y: 110 }] });
    await session.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await expect(page.locator('.fox-actor.floating')).toBeVisible();
    expect(await page.evaluate(() => localStorage.getItem('trozi.home.fox'))).toBeNull();
    const dropped = (await fox.boundingBox())!;
    expect(dropped.x + dropped.width / 2).toBeCloseTo(60, 0);
    expect(dropped.y + dropped.height / 2).toBeCloseTo(110, 0);
    await expect(page.locator('.fox-speech')).toBeHidden();
    expect(await page.evaluate(() => window.scrollY)).toBe(0);
    await fox.tap();
    await expect(page.getByRole('button', { name: 'Đưa cáo về chỗ cũ' })).toBeInViewport();
    await expect(page.locator('.fox-speech')).toContainText('Hôm nay');
    await page.setViewportSize({ width: 700, height: 320 });
    await page.getByRole('button', { name: 'Đưa cáo về chỗ cũ' }).tap();
    await expect(page.locator('.fox-actor.floating')).toHaveCount(0);
    expect(errors).toEqual([]);
  });

  test('tapping the fox leaves room search usable', async ({ page, baseURL }) => {
    const { errors } = await publicPage(page, baseURL!);
    await page.goto('/');
    const fox = page.locator('.page-mascot');
    await fox.tap();
    await expect(fox.locator('span > span').last()).toHaveCSS('opacity', '1');
    const panel = page.getByRole('group', { name: 'Cáo Trozi' });
    await expect(panel.getByRole('button', { name: 'Xanh da trời' })).toHaveCount(0);
    await panel.getByRole('button', { name: 'Nói tiếp' }).tap();
    const bounds = (await panel.boundingBox())!;
    expect(bounds.x).toBeGreaterThanOrEqual(0);
    expect(bounds.y).toBeGreaterThanOrEqual(56);
    expect(bounds.y + bounds.height).toBeLessThanOrEqual((await page.locator('.discovery-search').boundingBox())!.y);
    await page.locator('.discovery-search .discovery-cta').tap();
    await expect(page).toHaveURL(/\/rooms/);
    await expect(fox).toHaveCount(0);
    expect(errors).toEqual([]);
  });
});

test('room list fetches the map only after switching views', async ({ page, baseURL }) => {
  const { requests, errors } = await publicPage(page, baseURL!);
  await page.goto('/rooms');
  const map = page.getByRole('button', { name: 'Bản đồ', exact: true });
  await expect(map).toBeVisible();
  const mapRequested = () => requests.some(path => /mapConfig|RoomMapDisplay|leaflet/i.test(path));
  expect(mapRequested()).toBe(false);
  await map.click();
  await expect(page.locator('.leaflet-container')).toBeVisible();
  expect(mapRequested()).toBe(true);
  await page.getByRole('button', { name: 'Danh sách', exact: true }).click();
  await expect(page.locator('.leaflet-container')).toHaveCount(0);
  expect(errors).toEqual([]);
});
