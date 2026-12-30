import { DiscoveryTools } from '../components/room/DiscoveryTools';
import { Comparison, MatchAction, MatchBanner, MatchSetup } from '../components/room/TroziMatch';
import { distanceFrom, matchRoom, readMatch, type Preferences, type Costs } from '../utils/troziMatch';
import { ActiveFilters, RoomFilters } from '../components/RoomFilters';
import { SORT_OPTIONS, updateParams } from '../constants/roomFilters';
import { isInVietnam } from '../utils/vietnamBounds';
import { matchCuratedPlaces, searchVietnamPlaces, stripAccents, type GeoPlace } from '../utils/vietnamGeocoder';
import './Rooms.css';
import React, { lazy, Suspense, useState, useEffect } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useAuth } from '../store/AuthContext';
import { Map as MapIcon, List, SlidersHorizontal } from 'lucide-react';
import api from '../apis/axiosClient';
import { useQuery, useInfiniteQuery } from '@tanstack/react-query';
import { queryKeys } from '../apis/queryClient';
import { ListingGridSkeleton } from '../components/skeleton/ListingCardSkeleton';
import { SkeletonBox } from '../components/skeleton/SkeletonBox';
import { ListingCard } from '../components/ListingCard';
import { RoomsNotFoundBanner } from '../components/ConciergeBanner';
import { useRoomFavorites } from '../hooks/useRoomFavorites';

const RoomMapDisplay = lazy(() => import('../components/RoomMapDisplay').then(m => ({ default: m.RoomMapDisplay })));

interface RoomPage {
  content: Room[];
  totalElements: number;
  number: number;
  last: boolean;
}

interface Amenity {
  id: number;
  amenityName: string;
  amenityIcon: string;
}

interface Room extends Costs {
  status?: string;
  onHold?: boolean;
  availabilityConfirmedAt?: string;
  sampleListing?: boolean;
  id: number;
  roomName: string;
  address: string;
  area: number;
  price: number;
  description: string;
  images: Array<{ id: number; imageUrl: string; isCover: boolean }>;
  ratingAverage: number;
  ratingCount: number;
  landlordId: number;
  landlordName: string;
  landlordAvatar?: string;
  landlordVerified: boolean;
  latitude: number;
  longitude: number;
  createdAt: string;
}

export const Rooms: React.FC = () => {
  const { user } = useAuth();
  return <RoomResults key={user?.id ?? 'guest'} />;
};

function RoomResults() {
  const { showToast, user } = useAuth();
  const key = 'trozi-match:' + (user?.id ?? 'guest');
  const [profile, setProfile] = useState(() => readMatch(key));
  const [selected, setSelected] = useState<number[]>(() => {
    try {
      const ids = JSON.parse(sessionStorage.getItem(key + ':ids') || '[]');
      return Array.isArray(ids) ? [...new Set<number>(ids.filter(Number.isSafeInteger))].slice(0, 4) : [];
    } catch { return []; }
  });
  const [dialog, setDialog] = useState<'setup' | 'compare' | 'adjust' | null>(null);
  const [limit, setLimit] = useState(12);
  useEffect(() => {
    try {
      sessionStorage.setItem(key + ':ids', JSON.stringify(selected));
      sessionStorage.setItem(key, JSON.stringify(profile));
    } catch { /* Selection still works in memory. */ }
  }, [selected, profile, key]);
  const toggle = (id: number) => {
    if (selected.includes(id)) {
      setSelected(selected.filter(value => value !== id));
      if (selected.length <= 2) setDialog(null);
    } else if (selected.length === 4) {
      showToast('Chọn tối đa 4 phòng. Bỏ một phòng để chọn phòng khác.', 'warning');
    } else setSelected([...selected, id]);
  };
  const applyMatch = (p: Preferences | null) => {
    setLimit(12);
    setProfile(p);
    setDialog(dialog === 'adjust' ? 'compare' : null);
  };
  const [searchParams, setSearchParams] = useSearchParams();

  const sortBy = searchParams.get('sortBy') ?? 'ranked';
  const direction = searchParams.get('direction')?.toUpperCase() ?? 'DESC';
  const sortIndex = SORT_OPTIONS.findIndex(item => item.sortBy === sortBy && item.direction === direction);
  const applied = updateParams(searchParams, { sortBy: '', direction: '' });
  const geocoding = React.useRef<AbortController | null>(null);
  useEffect(() => () => geocoding.current?.abort(), [searchParams]);

  // Map & radius anchor state (anchor stays fixed until user explicitly sets GPS / searches address / pins on map)
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [filtersCollapsed, setFiltersCollapsed] = useState(false);
  const [isMapView, setIsMapView] = useState(false);
  const lat = Number(searchParams.get('lat'));
  const lng = Number(searchParams.get('lng'));
  const hasAnchor = isInVietnam(lat, lng);
  const [radiusEnabled, setRadiusEnabled] = useState(hasAnchor && Number(searchParams.get('radius')) > 0);
  const [radius, setRadius] = useState(searchParams.get('radius') || '5');
  const [centerLat, setCenterLat] = useState(hasAnchor ? lat : 21.0285);
  const [centerLng, setCenterLng] = useState(hasAnchor ? lng : 105.8542);
  const [anchorLabel, setAnchorLabel] = useState(hasAnchor ? 'Điểm đã chọn' : 'Trung tâm Hà Nội');
  const [isPinning, setIsPinning] = useState(false);
  const [locating, setLocating] = useState(false);
  const [geocodingPlace, setGeocodingPlace] = useState(false);

  const { favorites, handleToggleFavorite } = useRoomFavorites();
  const { data: allAmenities = [] } = useQuery({
    queryKey: queryKeys.amenities,
    queryFn: () => api.get<Amenity[]>('/amenities').then(r => r.data),
  });
  const paramsString = searchParams.toString();
  const center = radiusEnabled ? { lat: centerLat, lng: centerLng, name: anchorLabel } : undefined;
  const filters = new URLSearchParams(paramsString);
  if (profile?.strictBudget) {
    filters.set('budget', String(profile.budget));
    filters.set('people', String(profile.people));
    filters.set('usage', profile.usage);
  }
  if (radiusEnabled) {
    filters.set('lat', String(centerLat));
    filters.set('lng', String(centerLng));
    filters.set('radius', radius);
  } else {
    filters.delete('lat');
    filters.delete('lng');
    filters.delete('radius');
  }
  filters.sort();
  const filterKey = filters.toString();
  const matching = Boolean(profile) && !isMapView;
  const pageSize = isMapView ? '60' : matching ? '100' : '12';
  const { data, isPending, isFetching, isFetchingNextPage, isError, hasNextPage, fetchNextPage, refetch } = useInfiniteQuery<RoomPage>({
    queryKey: [...queryKeys.roomsList(filterKey), pageSize],
    // Preview only the same filters while the larger Match page is loading.
    placeholderData: (previous, query) => matching && query?.queryKey[2] === filterKey
      && query.queryKey[3] === '12' ? previous : undefined,
    gcTime: 5 * 60_000,
    staleTime: 60_000,
    refetchOnMount: true,
    initialPageParam: 0,
    queryFn: async ({ pageParam, signal }) => {
      const params = new URLSearchParams(filterKey);
      params.set('page', String(pageParam));
      params.set('size', pageSize);
      return (await api.get<RoomPage>('/rooms', { params, signal })).data;
    },
    getNextPageParam: lastPage => lastPage.last || !lastPage.content.length ? undefined : lastPage.number + 1,
  });
  const rooms = React.useMemo(() => data?.pages.flatMap(page => page.content) ?? [], [data]);
  const ranked = React.useMemo(() => {
    if (!profile || isMapView) return rooms.map(room => ({ room, result: undefined }));
    return [...new Map<number, Room>(rooms.map(room => [room.id, room])).values()]
      .map(room => ({ room, result: matchRoom(room, profile) }))
      .filter(({ result }) => !result.unavailable)
      .sort((a, b) => (b.result.score ?? 0) - (a.result.score ?? 0)
        || a.result.perPerson - b.result.perPerson || a.room.id - b.room.id);
  }, [rooms, profile, isMapView]);
  const visible = matching ? ranked.slice(0, limit) : ranked;
  const sentinel = React.useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!hasNextPage || isFetching || isError) return;
    if (matching && (data?.pages.length ?? 0) >= 3) return;
    // Map pins must not depend on scrolling the list beside the map.
    if (isMapView || matching) {
      void fetchNextPage({ cancelRefetch: false });
      return;
    }
    const target = sentinel.current;
    if (!target) return;
    const observer = new IntersectionObserver(([entry]) => {
      if (entry.isIntersecting) {
        observer.disconnect();
        void fetchNextPage({ cancelRefetch: false });
      }
    }, { rootMargin: '250px' });
    observer.observe(target);
    return () => observer.disconnect();
  }, [hasNextPage, isFetching, isError, isMapView, fetchNextPage, filterKey, rooms.length, matching, data?.pages.length]);

  const commit = (params: URLSearchParams) => {
    const next = updateParams(params, {
      sortBy: searchParams.get('sortBy') ?? '',
      direction: searchParams.get('direction') ?? '',
    });
    setFiltersOpen(false);
    setSearchParams(next);
  };

  const handleClearFilters = () => {
    geocoding.current?.abort();
    setRadiusEnabled(false);
    setIsPinning(false);
    if (profile?.strictBudget) applyMatch(null);
    commit(new URLSearchParams());
  };

  const handleUseCurrentLocation = () => {
    if (!navigator.geolocation) {
      showToast('Trình duyệt của bạn không hỗ trợ định vị GPS.', 'warning');
      return;
    }
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      position => {
        setLocating(false);
        const { latitude, longitude } = position.coords;
        if (!isInVietnam(latitude, longitude)) {
          showToast('Vị trí GPS của bạn đang nằm ngoài phạm vi Việt Nam.', 'warning');
          return;
        }
        setCenterLat(latitude);
        setCenterLng(longitude);
        setAnchorLabel('Vị trí hiện tại của bạn');
        setRadiusEnabled(true);
        setIsPinning(false);
        setIsMapView(true);
        setFiltersOpen(false);
        showToast(`Đã đặt tâm tìm kiếm tại vị trí của bạn (${radius} km).`, 'success');
      },
      error => {
        setLocating(false);
        const msg = error.code === error.PERMISSION_DENIED
          ? 'Bạn đã từ chối quyền truy cập vị trí. Hãy cho phép định vị hoặc ghim trực tiếp trên bản đồ.'
          : 'Không lấy được vị trí hiện tại. Vui lòng thử lại hoặc nhập địa điểm.';
        showToast(msg, 'warning');
      },
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 }
    );
  };

  const applyPlaceSelection = (place: GeoPlace, forceClearSearch = false) => {
    setCenterLat(place.lat);
    setCenterLng(place.lng);
    setAnchorLabel(place.name);
    setRadiusEnabled(true);
    setIsPinning(false);
    setIsMapView(true);
    setFiltersOpen(false);

    // Nếu trước đó đang lọc từ khóa ở tỉnh/quận khác xung đột với vị trí mới -> tự gỡ từ khóa cũ để tránh 0 phòng oan
    const currentKeyword = searchParams.get('search')?.trim();
    if (currentKeyword) {
      const kwNorm = stripAccents(currentKeyword);
      const placeNorm = stripAccents(`${place.name} ${place.address}`);
      if (forceClearSearch || !placeNorm.includes(kwNorm)) {
        setSearchParams(updateParams(searchParams, { search: '' }));
      }
    }
    showToast(`Đã đặt tâm tìm kiếm quanh ${place.name} (${radius} km).`, 'success');
  };

  const handleLocateAddress = async (queryText: string) => {
    geocoding.current?.abort();
    const controller = new AbortController();
    geocoding.current = controller;
    setGeocodingPlace(true);
    try {
      const places = await searchVietnamPlaces(queryText, controller.signal, 3);
      if (controller.signal.aborted) return;
      const best = places[0];
      if (!best) {
        showToast(
          `Không tìm thấy địa điểm khớp với "${queryText}". Vui lòng chọn từ gợi ý hoặc nhập kèm Quận/Thành phố.`,
          'warning'
        );
        return;
      }
      applyPlaceSelection(best);
    } catch {
      if (!controller.signal.aborted) showToast('Không tra cứu được tọa độ địa điểm. Vui lòng thử lại.', 'warning');
    } finally {
      if (!controller.signal.aborted) setGeocodingPlace(false);
    }
  };

  const handlePinLocation = (lat: number, lng: number) => {
    if (!isInVietnam(lat, lng)) {
      showToast('Vui lòng ghim vị trí trong lãnh thổ Việt Nam.', 'warning');
      return;
    }
    setCenterLat(lat);
    setCenterLng(lng);
    setAnchorLabel(`Điểm đã ghim (${lat.toFixed(4)}, ${lng.toFixed(4)})`);
    setRadiusEnabled(true);
    setIsPinning(false);
    showToast(`Đã ghim tâm tìm kiếm mới (bán kính ${radius} km).`, 'success');
  };

  const handleStartPinning = () => {
    setIsMapView(true);
    setIsPinning(prev => !prev);
    setFiltersOpen(false);
  };

  const restoreSearch = (params: URLSearchParams) => {
    geocoding.current?.abort();
    const x = Number(params.get('lat')), y = Number(params.get('lng'));
    const anchored = isInVietnam(x,y) && Number(params.get('radius')) > 0;
    setRadiusEnabled(anchored);
    if (anchored) {
      setCenterLat(x); setCenterLng(y); setRadius(params.get('radius')!);
      setAnchorLabel(matchCuratedPlaces('',500).find(p => p.lat===x && p.lng===y)?.name ?? 'Điểm đã lưu');
    }
    setIsPinning(false); setFiltersOpen(false); setIsMapView(false);
    const budget = Number(params.get('budget'));
    applyMatch(budget ? { budget, people: Number(params.get('people')) || 1,
      usage: (params.get('usage') as Preferences['usage']) || 'medium', place: '', strictBudget: true } : null);
    for (const k of ['budget','people','usage','lat','lng','radius']) params.delete(k);
    setSearchParams(params);
  };

  const handleApplyFilters = async (params: URLSearchParams) => {
    for (const field of ['price', 'area']) {
      const min = params.get(field + 'Min');
      const max = params.get(field + 'Max');
      if (min && max && Number(min) > Number(max)) {
        showToast('Giá trị “Từ” phải nhỏ hơn hoặc bằng giá trị “Đến”', 'warning');
        return;
      }
    }

    geocoding.current?.abort();
    const search = params.get('search');
    if (isMapView && search && search !== searchParams.get('search')) {
      const controller = new AbortController();
      geocoding.current = controller;
      try {
        const places = await searchVietnamPlaces(search, controller.signal, 1);
        const best = places[0];
        if (best && !controller.signal.aborted) {
          setCenterLat(best.lat);
          setCenterLng(best.lng);
          setAnchorLabel(best.name);
        }
      } catch {
        if (!controller.signal.aborted) showToast('Không tìm được tọa độ, giữ nguyên tâm bản đồ.', 'warning');
      }
      if (controller.signal.aborted) return;
    }
    commit(params);
  };

  return (
    <div className={`container-full search-page${isMapView ? ' map-search-page' : ''}`}>
      <div className={`search-layout${isMapView ? ' with-map' : ''}${filtersCollapsed ? ' filters-collapsed' : ''}`}>
        <RoomFilters key={applied.toString()} params={applied} amenities={allAmenities}
          open={filtersOpen} onClose={() => setFiltersOpen(false)}
          collapsed={filtersCollapsed} onToggleCollapse={() => setFiltersCollapsed(value => !value)}
          radius={radius}
          radiusEnabled={radiusEnabled}
          anchorLabel={anchorLabel}
          isPinning={isPinning}
          locating={locating}
          geocodingPlace={geocodingPlace}
          onRadiusChange={setRadius}
          onToggleRadius={enabled => { setRadiusEnabled(enabled); if (!enabled) setIsPinning(false); }}
          onUseCurrentLocation={handleUseCurrentLocation}
          onLocateAddress={handleLocateAddress}
          onSelectPlace={applyPlaceSelection}
          onStartPinning={handleStartPinning}
          onApply={handleApplyFilters} onClear={handleClearFilters} />
        <main className="results-pane" aria-label="Kết quả tìm phòng">
          <div className="sticky-toolbar">
            {matching ? <strong className="tm-title">Điểm phù hợp</strong> : <label className="room-sort">
              Sắp xếp
              <select value={Math.max(0, sortIndex)} onChange={event => {
                const option = SORT_OPTIONS[Number(event.target.value)];
                setSearchParams(updateParams(searchParams, { sortBy: option.sortBy, direction: option.direction }));
              }}>
                {SORT_OPTIONS.map((item, index) => <option key={item.label} value={index}>{item.label}</option>)}
              </select>
            </label>}
            <div className="room-view-switch">
              <button type="button" aria-pressed={!isMapView} onClick={() => setIsMapView(false)}>
                <List size={16} /> Danh sách
              </button>
              <button type="button" aria-pressed={isMapView} onClick={() => setIsMapView(true)}>
                <MapIcon size={16} /> Bản đồ
              </button>
            </div>
          </div>
          <ActiveFilters
            params={applied}
            amenities={allAmenities}
            onApply={commit}
            onClear={handleClearFilters}
            radiusEnabled={radiusEnabled}
            radius={radius}
            anchorLabel={anchorLabel}
            onClearRadius={() => { setRadiusEnabled(false); setIsPinning(false); }}
          />
          <button className="btn btn-outline mobile-filter-toggle" aria-expanded={filtersOpen}
            aria-controls="room-filters" onClick={() => setFiltersOpen(!filtersOpen)}>
            <SlidersHorizontal size={16} /> Bộ lọc tìm phòng
          </button>
          <DiscoveryTools filterKey={filterKey} restore={restoreSearch}
            availableOnly={searchParams.get('availableOnly')==='true'}
            toggle={() => setSearchParams(updateParams(searchParams,{ availableOnly: searchParams.get('availableOnly')==='true' ? '' : 'true' }))}
            selectSchool={(school, km) => {
              geocoding.current?.abort();
              setCenterLat(school.lat); setCenterLng(school.lng); setAnchorLabel(school.name);
              setRadius(km); setRadiusEnabled(true); setIsPinning(false); setLimit(12);
              setSearchParams(updateParams(searchParams,{ search:'',lat:'',lng:'',radius:'' }));
            }}/>
          {(!isMapView || profile?.strictBudget) && <MatchBanner profile={profile} edit={() => setDialog('setup')} clear={() => applyMatch(null)}
            scope={isFetching ? 'Đang chấm điểm…' : ranked.length + ' phòng được xếp hạng trên ' + rooms.length + ' tin đã tải'} />}
          {!matching && !isMapView && data?.pages[0]?.totalElements != null && (
            <p className="result-count" role="status">{data.pages[0].totalElements.toLocaleString('vi-VN')} phòng phù hợp</p>
          )}
          <div className="feed-column">
            {isPending ? (
              <ListingGridSkeleton count={12} />
            ) : isError && !data ? (
              <button className="btn btn-outline" onClick={() => refetch()}>Thử tải lại danh sách phòng</button>
            ) : matching && !ranked.length && rooms.length > 0 ? (
              <div className="empty-state">{isFetching ? 'Đang tìm thêm phòng…' : 'Chưa có phòng đủ chỗ trong các tin đã tải. Hãy điều chỉnh số người hoặc bộ lọc.'}</div>
            ) : rooms.length === 0 ? (
              <div className="empty-state">
                <div className="empty-state-icon">🔍</div>
                <h3>Không tìm thấy phòng trọ</h3>
                <p>
                  {radiusEnabled
                    ? `Chưa có phòng đang hiển thị trong bán kính ${radius} km quanh ${anchorLabel}.`
                    : 'Không có phòng trọ nào khớp với bộ lọc của bạn. Hãy thử nới lỏng các tiêu chí.'}
                </p>
                <div style={{ display: 'flex', justifyContent: 'center', gap: '8px', flexWrap: 'wrap' }}>
                  {radiusEnabled && Number(radius) < 15 && (
                    <button type="button" onClick={() => setRadius('15')} className="btn btn-primary btn-sm">
                      Mở rộng lên 15 km
                    </button>
                  )}
                  <button type="button" onClick={handleClearFilters} className="btn btn-outline btn-sm">
                    Xóa bộ lọc
                  </button>
                </div>
              </div>
            ) : (
              <>
                {visible.map(({ room, result }) => (
                  <div key={room.id} className="listing-cell">
                    <ListingCard room={room} saved={favorites.has(room.id)} onSave={handleToggleFavorite}>
                      {(room.onHold || center || room.availabilityConfirmedAt) && <div className="discovery-meta">
                        {room.onHold && <b>Đang giữ · Có thể chờ</b>}
                        {center && <span title={'Đường thẳng đến ' + center.name}>{distanceFrom(center,room)} đường thẳng</span>}
                        {!room.onHold && room.availabilityConfirmedAt && <span>Đăng / xác nhận {new Date(room.availabilityConfirmedAt).toLocaleDateString('vi-VN')}</span>}
                      </div>}
                      {!isMapView && <MatchAction result={result} name={room.roomName} selected={selected.includes(room.id)} toggle={() => toggle(room.id)} />}
                    </ListingCard>
                  </div>
                ))}
                {isFetchingNextPage && <ListingGridSkeleton count={3} />}
              </>
            )}
          </div>
          {matching && ranked.length > limit && <button className="btn btn-outline tm-more" onClick={() => setLimit(limit + 12)}>Xem thêm phòng</button>}
          {matching && hasNextPage && !isError && (data?.pages.length ?? 0) >= 3 && <button className="btn btn-outline tm-more" disabled={isFetching} onClick={() => fetchNextPage()}>Chấm thêm 100 tin</button>}
          {hasNextPage && (isError
            ? <button className="btn btn-outline" onClick={() => fetchNextPage()}>Thử tải thêm phòng</button>
            : !isMapView && <div ref={sentinel} aria-hidden="true" style={{ height: 1 }} />)}
          {!isPending && !hasNextPage && ranked.length > 0 && ranked.length === visible.length && (
            <RoomsNotFoundBanner currentSearch={searchParams.get('search') || ''} />
          )}
        </main>

        {!isMapView && selected.length > 0 && <div className="tm-tray">
          <span>{selected.length}/4 phòng</span>
          <button className="btn btn-primary" disabled={selected.length < 2} onClick={() => setDialog('compare')}>
            {selected.length < 2 ? 'Chọn thêm 1 phòng' : 'So sánh ngay'}
          </button>
          <button onClick={() => setSelected([])}>Bỏ hết</button>
        </div>}
        {dialog === 'compare' && <Comparison center={center} ids={selected} viewer={user?.id} profile={profile} toggle={toggle}
          close={() => setDialog(null)} edit={() => setDialog('adjust')} />}
        {(dialog === 'setup' || dialog === 'adjust') && <MatchSetup current={profile} apply={applyMatch}
          close={() => setDialog(dialog === 'adjust' ? 'compare' : null)} />}
        {isMapView && (
          <aside className="map-fixed-container">
            <Suspense fallback={<SkeletonBox height={520} />}>
              <RoomMapDisplay
                rooms={rooms}
                loading={isFetching}
                centerLat={centerLat}
                centerLng={centerLng}
                radius={Number(radius)}
                radiusEnabled={radiusEnabled}
                anchorLabel={anchorLabel}
                isPinning={isPinning}
                locating={locating}
                onPinLocation={handlePinLocation}
                onTogglePinning={() => setIsPinning(prev => !prev)}
                onUseCurrentLocation={handleUseCurrentLocation}
              />
            </Suspense>
          </aside>
        )}
      </div>
    </div>
  );
};
