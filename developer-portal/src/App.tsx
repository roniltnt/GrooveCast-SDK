import { BrowserRouter, Navigate, Outlet, Route, Routes } from 'react-router-dom';

import { TopBar }    from './components/layout/TopBar';
import { NavSidebar } from './components/layout/NavSidebar';
import DashboardPage from './pages/DashboardPage';
import HeatmapPage   from './pages/HeatmapPage';

function AppLayout() {
  return (
    <div className="h-screen flex flex-col overflow-hidden bg-[#06061a] text-slate-100">
      <TopBar />
      <div className="flex flex-1 min-h-0">
        <NavSidebar />
        <div className="flex-1 overflow-hidden">
          <Outlet />
        </div>
      </div>
    </div>
  );
}

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route element={<AppLayout />}>
          <Route index          element={<DashboardPage />} />
          <Route path="heatmap" element={<HeatmapPage />} />
          <Route path="*"       element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
    </BrowserRouter>
  );
}
