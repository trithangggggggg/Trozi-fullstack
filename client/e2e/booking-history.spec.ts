import { expect, test, type Page } from '@playwright/test';

async function setup(page: Page, role: string, status: string, holdStage: string) {
  const user = { id: 42, role, fullName: 'An', email: 'test@example.org', ekycStatus: 'VERIFIED' };
  await page.addInitScript(data => {
    localStorage.setItem('accessToken','qa-test');
    localStorage.setItem('user', JSON.stringify(data));
    localStorage.setItem('trozi_onboarding_v2_' + data.role + '_' + data.id,'done');
  }, user);
  const booking = { id: 73, status, holdStage, createdAt: '2026-12-01T10:00:00',
    tenant: { id: 21, fullName: 'Người thuê' },
    room: { id: 8, roomName: 'Studio cạnh trường', area: 25, address: 'Hà Nội', price: 3000000, landlord: { id: 5, fullName: 'Chủ trọ' } },
    rejectReason: '', landlordCancelledAt: '', depositAmount: status === 'DEPOSIT_CONFIRMED' ? 50000 : null };
  const entries = [
    { id: 1, actor: 'TENANT', kind: 'HOLD_REQUESTED', occurredAt: '2026-12-01T06:00:00Z', reason: '' },
  ];
  let hidden = false;
  await page.route('**/*', route => {
    const req = route.request();
    const url = new URL(req.url());
    if (url.origin !== 'http://127.0.0.1:5196' || url.pathname.startsWith('/ws')) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();
    const path = url.pathname.slice(4);
    const send = (json: unknown) => route.fulfill({ json });
    if (path === '/users/profile') return send(user);
    if (path === '/rental-requests/73/history') return send({ complete: true, entries });
    if (path === '/rental-requests/73') {
      if (req.method() === 'DELETE') hidden = true;
      return send(booking);
    }
    if (path.includes('/rental-requests/73/') && req.method() === 'PUT') {
      booking.rejectReason = req.postDataJSON()?.reason;
      if (status === 'PENDING') booking.status = role === 'TENANT' ? 'CANCELLED' : 'REJECTED';
      else booking.landlordCancelledAt = '2026-12-01T10:35:00';
      entries.unshift({ id: 2, actor: role, kind: booking.landlordCancelledAt ? 'OWNER_CANCELLED' : booking.status,
        reason: booking.rejectReason, occurredAt: '2026-12-01T06:35:00Z' });
      return send(booking);
    }
    if (path.includes('rental-requests')) return send({ content: hidden ? [] : [booking], totalPages: 1, totalElements: 1 });
    if (path.endsWith('reputation')) return send({ score:80, history:[] });
    return send([]);
  });
}

test('booking history · tenant can cancel, see the reason on mobile and hide a closed request', async ({page}) => {
  await setup(page, 'TENANT', 'PENDING', 'INTERESTED');
  await page.setViewportSize({width:360,height:760});
  await page.goto('/tenant/requests');
  await page.getByRole('button',{ name:'Hủy', exact:true }).click();
  await page.getByLabel('Lý do',{exact:true}).fill('Mình chuyển trường');
  await page.getByRole('button',{ name:'Xác nhận hủy' }).click();
  await expect(page.getByText(/Mình chuyển trường/)).toBeVisible();
  await page.getByPlaceholder(/Tìm mã LH/).fill('LH73');
  await page.getByTitle('Xem chi tiết lịch hẹn').click();
  const trail = page.getByRole('region',{name:'Lịch sử đặt phòng'});
  await expect(trail.getByRole('listitem')).toHaveCount(2);
  await expect(trail.getByRole('listitem').first()).toContainText('Mình chuyển trường');
  await expect(trail.getByRole('listitem').last()).toContainText('13:00');
  await expect(trail).toContainText('Yêu cầu giữ phòng trực tiếp');
  expect(await trail.evaluate(e => e.scrollWidth <= e.clientWidth + 1)).toBe(true);
  await page.locator('.booking-details .modal-footer button').click();
  await page.getByTitle('Ẩn lịch hẹn cũ').click();
  await expect(page.getByRole('dialog')).toContainText('Bên còn lại');
  await page.getByRole('button',{name:'Xác nhận ẩn'}).click();
  await expect(page.getByTitle('Xem chi tiết lịch hẹn')).toHaveCount(0);
});

for (const paid of [false,true]) {
  test('booking history · landlord reason for ' + (paid ? 'paid cancellation' : 'refusing a hold'), async ({page}) => {
    await page.setViewportSize({width:375,height:740});
    await setup(page, 'LANDLORD', paid ? 'DEPOSIT_CONFIRMED' : 'PENDING', paid ? 'SIGNING' : 'INTERESTED');
    await page.goto('/landlord/requests');
    await page.getByRole('button',{name:paid ? 'Hủy giữ phòng' : 'Từ chối giữ phòng',exact:true}).click();
    const dialog = page.getByRole('dialog');
    const submit = dialog.getByRole('button',{name:/Xác nhận/});
    await submit.click();
    await expect(dialog.getByRole('alert')).toContainText('lý do');
    await dialog.getByLabel('Lý do',{exact:true}).fill('Sửa lại đường nước');
    const pending = page.waitForRequest(r => r.url().includes('/rental-requests/73/') && r.method()==='PUT');
    await submit.click();
    expect((await pending).postDataJSON()).toEqual({ reason:'Sửa lại đường nước' });
    await expect(page.getByText('Sửa lại đường nước',{exact:true}).filter({visible:true})).toBeVisible();
    if (paid) await expect(page.getByText(/Đã hủy · Chờ hoàn cọc/).filter({visible:true})).toBeVisible();
  });
}

test('booking history · admin can retry a failed read without inventing older events', async ({page}) => {
  await setup(page, 'ADMIN','REJECTED','INTERESTED');
  let failed = true;
  await page.route('**/rental-requests/73/history',route => failed ? route.fulfill({status:503,json:{}})
    : route.fulfill({json:{complete:false, entries:[]}}));
  await page.goto('/admin/rental-requests');
  await page.getByTitle('Xem chi tiết').click();
  const list = page.getByRole('region',{name:'Lịch sử đặt phòng'});
  await expect(list.getByRole('alert')).toBeVisible({timeout:10000});
  failed=false;
  await list.getByRole('button',{name:'Tải lại lịch sử'}).click();
  await expect(list).toContainText('Một số mốc chưa được ghi nhận');
  await expect(list.getByRole('listitem')).toHaveCount(0);
});

test('booking history · older pages can be searched by booking code', async ({page}) => {
  await setup(page,'TENANT','CANCELLED','VIEWING');
  await page.route('**/api/rental-requests/my-requests*',route => {
    const page = Number(new URL(route.request().url()).searchParams.get('page'));
    const row = {id: page ? 100 : 101, createdAt:'2026-12-01', status:'CANCELLED', room: {
      id: 8, price: 3000000, roomName:page ? 'Phòng cũ' : 'Phòng mới', landlord:{fullName:'Chủ trọ'} }};
    return route.fulfill({json:{content:[row],totalPages:2,totalElements:2}});
  });
  await page.goto('/tenant/requests');
  await page.getByPlaceholder(/Tìm mã LH/).fill('LH100');
  await page.getByRole('button',{name:'Tải thêm lịch cũ'}).click();
  await expect(page.getByText('Phòng cũ',{exact:true})).toBeVisible();
  await expect(page.getByText('Phòng mới',{exact:true})).toHaveCount(0);
});
