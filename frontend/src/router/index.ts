import { createRouter, createWebHistory } from 'vue-router';
import type { RouteRecordRaw } from 'vue-router';
import { checkAuth } from '@/api/auth';
import { useUserStore } from '@/stores/userStore';

// 첫 화면(상품 목록). 로그인 때 메뉴 데이터로 등록되는 경로다.
export const HOME_PATH = '/market/itemList';

// 첫 화면으로 이동. 메뉴가 아직 등록되지 않았으면(로그인 전) 로그인 화면으로 보낸다.
const redirectToHome = () =>
  router.getRoutes().some((route) => route.path === HOME_PATH) ? HOME_PATH : '/login';

// 라우트 타입 명시
const routes: RouteRecordRaw[] = [
  { path: '/', redirect: redirectToHome },
  { path: '/main', redirect: redirectToHome },   // 예전 주소(즐겨찾기 등) 호환
  {
    path: '/login',
    component: () => import('@/pages/common/login.vue'),
  },
  {
    path: '/',
    name: 'DefaultLayout',
    component: () => import('@/layouts/DefaultLayout.vue'),
    children: [
      {
        path: '/market/itemNew',
        component: () => import('@/pages/market/itemNew.vue'),
        meta: { requiresAuth: true },
      },  
      {
        path: '/market/itemDetail',
        component: () => import('@/pages/market/itemDetail.vue'),
        meta: { requiresAuth: true },
      },           
    ],
  },
  {
    path: '/notFound',
    name: 'NotFound',
    component: () => import('@/pages/error/not-found.vue'),
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/notFound',
  },
];

const router = createRouter({
  history: createWebHistory(),
  routes,
});

// 전역 가드 (타입 자동 추론됨)
let myInfoFetched = false; 
router.beforeEach(async (to, from, next) => {
  const userStore = useUserStore();

  // 사용자 정보 조회
  if (to.meta.requiresAuth && !myInfoFetched && !userStore.user) {
    myInfoFetched = true;
    await userStore.fetchMyInfo();
  }

  //로그인 및 권한 검증
  if (to.meta.requiresAuth) {
    const isAuthenticated = await checkAuth(to.path, userStore);
    if (!isAuthenticated) {
      return next('/login');
    }
  }  

  // 현재 경로 권한 세팅
  userStore.setCurrentAuth(to.path);
  next();
});

export default router;
