import { expect, test, type Page } from '@playwright/test';

const rooms = [8,9,10,11,12].map((id,i) => ({
  id, price: 3000000 - i*50000, address: 'Hà Nội', area: 25, images: [], roomName: 'Studio ' + id,
  status: 'DISPLAYING', landlordName: 'Chủ trọ', landlordId: 7, amenities: [], description: 'Cạnh trường',
  electricityPrice: 3000, waterPrice: 20000, cleaningFee: 0, internetPrice: 0, parkingFee: 50000,
  ratingAverage: 4.8, ratingCount: 2, latitude: 21.007, longitude: 105.844, maxCapacity: 2, onHold: i===0,
}));

async function setup(page: Page, role='TENANT') {
  const user = { id: 42, role, fullName: 'An', email: 'test@example.org', ekycStatus: 'VERIFIED' };
  await page.addInitScript(data => {
    localStorage.setItem('accessToken','qa-test');
    localStorage.setItem('user', JSON.stringify(data));
    localStorage.setItem('trozi_onboarding_v2_' + data.role + '_' + data.id,'done');
  }, user);
  let joined = false;
  let saved: {id:number; name:string; alerts:boolean; filters:object}[] = [];
  await page.route('**/*', route => {
    const req = route.request();
    const url = new URL(req.url());
    const path = url.pathname.replace(/^\/api/,'');
    if (url.origin !== 'http://127.0.0.1:5196' || path.startsWith('/ws')) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();
    if (path==='/users/profile') return route.fulfill({json:user});
    if (path==='/rooms' || path==='/rooms/my-listings') {
      const content = rooms.filter(r => !r.onHold || url.searchParams.get('availableOnly')!=='true');
      return route.fulfill({json:{content,number:0,last:true,totalElements:content.length,totalPages:1}});
    }
    if (/^\/rooms\/\d+$/.test(path)) return route.fulfill({json:rooms.find(r=>path==='/rooms/'+r.id)});
    if (path==='/tenant/room-waits/8') {
      joined = req.method()==='PUT';
      return route.fulfill({json:{}});
    }
    if (path==='/tenant/room-waits') return route.fulfill({json:joined ? [{roomId:8,roomName:'Studio 8',position:2}] : []});
    if (path==='/tenant/saved-searches') {
      if (req.method()==='POST') saved = [{...req.postDataJSON(),id:51}];
      return route.fulfill({json:saved});
    }
    if (path==='/tenant/saved-searches/51') {
      if (req.method()==='DELETE') saved = [];
      else saved[0].alerts = url.searchParams.get('alerts')==='true';
      return route.fulfill({json:{}});
    }
    if (path==='/rental-requests/my-requests') return route.fulfill({json: {totalPages:1, totalElements:1,
      content:[{id:6,room:rooms[1],status:'ACCEPTED',holdStage:'PAYMENT_DUE',createdAt:'2026-12-01',
        stageDeadline:new Date(Date.now()+10*60000).toISOString(),viewingDeposit:50000}]}});
    if (path.includes('/landlord/rooms/') && path.endsWith('/availability')) return route.fulfill({json:{}});
    if (path.endsWith('/reputation')) return route.fulfill({json:{score:80,history:[]}});
    if (path.includes('/contracts/')) return route.fulfill({json:{content:[],totalPages:1}});
    return route.fulfill({json:[]});
  });
}

test('room discovery · wait on mobile and withdraw without a booking', async ({page}) => {
  await page.setViewportSize({width:360,height:740});
  await setup(page);
  const writes:string[]=[];
  page.on('request',r=>{if (r.method()!=='GET' && r.url().includes('rental-requests')) writes.push(r.url());});
  await page.goto('/rooms/8');
  await expect(page.getByRole('button',{name:'Đặt giữ phòng ngay'})).toHaveCount(0);
  await page.getByRole('button',{name:'Xem danh sách chờ'}).click();
  await page.getByRole('button',{name:'Tham gia danh sách chờ'}).click();
  await expect(page.getByText('Số thứ tự 2')).toBeVisible();
  await page.getByRole('link',{name:'Xem lịch hẹn và phòng đang chờ'}).click();
  const queue=page.getByRole('region',{name:'Phòng đang chờ'});
  await expect(queue).toContainText('Studio 8');
  await expect(page.getByRole('timer')).toContainText(/Còn \d+:\d\d/);
  await queue.getByRole('button',{name:'Rời danh sách'}).click();
  await expect(queue).toHaveCount(0);
  expect(writes).toHaveLength(0);
});

test('room discovery · school distance and live holds in a four-room comparison', async ({page}) => {
  await page.setViewportSize({width:390,height:844});
  await setup(page);
  await page.goto('/rooms');
  await page.getByRole('button',{name:'Gần trường',exact:true}).click();
  const school=page.getByRole('dialog',{name:'Tìm phòng gần trường'});
  await school.getByLabel('Trường hoặc tên viết tắt').fill('HUST');
  await school.getByLabel('Bán kính đường thẳng').selectOption('2');
  const query=page.waitForRequest(r=>r.url().includes('/rooms?') && new URL(r.url()).searchParams.get('radius')==='2');
  await school.getByRole('button',{name:/Bách khoa Hà Nội/}).first().click();
  expect(new URL((await query).url()).searchParams.has('lat')).toBeTruthy();
  await expect(page.locator('.discovery-meta').first()).toContainText('đường thẳng');
  for(const id of [8,9,10,11]) await page.getByRole('button',{name:'So sánh Studio '+id,exact:true}).click();
  await page.getByRole('button',{name:'So sánh ngay'}).click();
  const compare=page.getByRole('dialog',{name:'So sánh phòng'});
  await expect(compare).toContainText('Đang có lượt giữ');
  await expect(compare).toContainText('Đường thẳng đến Đại học Bách khoa');
  await expect(compare).toContainText('4.8 ★');
  expect(await compare.evaluate(el=>el.scrollWidth <= el.clientWidth+1)).toBeTruthy();
  await compare.getByRole('button',{name:'Đóng'}).click();
  const vacancies=page.getByRole('checkbox',{name:'Chỉ phòng trống'});
  await vacancies.click();
  await expect(vacancies).toBeChecked();
  await expect(page.locator('.listing-card')).toHaveCount(4);
  await expect(page.getByRole('button',{name:'So sánh Studio 8'})).toHaveCount(0);
});

test('room discovery · strict monthly budget saves, pauses, restores and deletes a filter', async ({page}) => {
  await setup(page);
  await page.goto('/rooms?search=Hanoi&amenityIds=1,3&unused=ignored');
  await page.getByRole('button',{name:'Thiết lập', exact:true}).click();
  const match=page.getByRole('dialog',{name:'Trozi Match'});
  await match.getByLabel(/Ngân sách/).fill('1900000');
  await match.getByRole('button',{name:'2 người'}).click();
  await match.getByLabel('Chỉ hiện phòng trong mức dự toán').check();
  const query=page.waitForRequest(r=>r.url().includes('/rooms?') && r.url().includes('budget=1900000'));
  await match.getByRole('button',{name:'Tìm phòng phù hợp'}).click();
  expect(new URL((await query).url()).searchParams.get('people')).toBe('2');
  const open=page.getByRole('button',{name:'Lưu bộ lọc',exact:true});
  await open.click();
  const dialog=page.getByRole('dialog',{name:'Bộ lọc đã lưu'});
  await dialog.getByLabel('Tên bộ lọc').fill('Hà Nội tháng 12');
  await dialog.getByLabel(/Báo trong Trozi/).check();
  const post=page.waitForRequest(r=>r.method()==='POST' && r.url().endsWith('saved-searches'));
  await dialog.getByRole('button',{name:'Lưu bộ lọc hiện tại'}).click();
  expect((await post).postDataJSON()).toEqual({name:'Hà Nội tháng 12',alerts:true,filters:{
    search:'Hanoi', amenityIds:[1,3],budget:1900000,people:2,usage:'medium',
  }});
  await dialog.getByRole('button',{name:'Tắt báo tin'}).click();
  await expect(dialog.getByRole('button',{name:'Bật báo tin'})).toBeVisible();
  await dialog.getByRole('button',{name:'Đóng'}).click();
  await page.getByRole('button',{name:'Tắt Trozi Match'}).click();
  await open.click();
  await dialog.getByRole('button',{name:'Áp dụng',exact:true}).click();
  await expect(page.locator('.tm-banner')).toContainText('1.900.000');
  await open.click();
  await dialog.getByRole('button',{name:'Xóa Hà Nội tháng 12'}).click();
  await dialog.getByRole('button',{name:'Xác nhận xóa'}).click();
  await expect(dialog.getByText('Hà Nội tháng 12')).toHaveCount(0);
});

test('room discovery · landlord can refresh availability on mobile', async ({page}) => {
  await page.setViewportSize({width:390,height:844});
  await setup(page, 'LANDLORD');
  await page.goto('/landlord/rooms');
  const button=page.getByRole('button',{name:'Xác nhận còn phòng'}).first();
  const request=page.waitForRequest(r=>r.url().endsWith('/availability') && r.method()==='PUT');
  await button.click();
  expect((await request).url()).toContain('/api/landlord/rooms/');
  await expect(page.locator('.toast-container')).toContainText('Đã xác nhận phòng còn trống.');
});

test('room discovery · a new hold disables submission without losing the typed message',async ({page})=>{
  await setup(page);
  let held = false;
  await page.route('**/api/rooms/9',r => r.fulfill({json:{...rooms[1],onHold:held}}));
  await page.route('**/api/rental-requests/9',r => {
    held=true;
    return r.fulfill({status:409,json:{message:'Phòng đang có lượt giữ.'}});
  });
  await page.goto('/rooms/9');
  await page.getByRole('button',{name:'Đặt giữ phòng ngay'}).click();
  const dialog=page.getByRole('dialog');
  await dialog.locator('textarea').fill('Em xin xem phòng');
  await dialog.getByRole('button',{name:'Yêu cầu giữ phòng'}).click();
  await expect(dialog.getByRole('button',{name:'Yêu cầu giữ phòng'})).toBeDisabled();
  await expect(dialog.locator('textarea')).toHaveValue('Em xin xem phòng');
});
