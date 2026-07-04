import { NavLink } from 'react-router-dom';
import styles from './NavSidebar.module.css';

interface NavEntry {
  to: string;
  label: string;
  end?: boolean;
  icon: (active: boolean) => JSX.Element;
}

const NAV: NavEntry[] = [
  {
    to: '/',
    label: 'Overview',
    end: true,
    icon: (active) => (
      <svg
        className={`w-4 h-4 transition-colors ${active ? 'text-indigo-400' : 'text-slate-600 group-hover:text-slate-400'}`}
        viewBox="0 0 20 20"
        fill="currentColor"
      >
        <path d="M2 10a8 8 0 018-8v8h8a8 8 0 11-16 0z" />
        <path d="M12 2.252A8.014 8.014 0 0117.748 8H12V2.252z" />
      </svg>
    ),
  },
  {
    to: '/heatmap',
    label: 'Heatmap',
    icon: (active) => (
      <svg
        className={`w-4 h-4 transition-colors ${active ? 'text-indigo-400' : 'text-slate-600 group-hover:text-slate-400'}`}
        viewBox="0 0 20 20"
        fill="currentColor"
      >
        <path fillRule="evenodd" d="M3 3a1 1 0 000 2v8a2 2 0 002 2h2.586l-1.293 1.293a1 1 0 101.414 1.414L10 15.414l2.293 2.293a1 1 0 001.414-1.414L12.414 15H15a2 2 0 002-2V5a1 1 0 100-2H3zm11 4a1 1 0 10-2 0v4a1 1 0 102 0V7zm-3 1a1 1 0 10-2 0v3a1 1 0 102 0V8zM8 9a1 1 0 00-2 0v2a1 1 0 102 0V9z" clipRule="evenodd" />
      </svg>
    ),
  },
];

export function NavSidebar() {
  return (
    <nav className={styles.sidebar}>
      <p className="text-[10px] text-slate-600 font-medium uppercase tracking-widest px-3 mb-2 select-none">
        Analytics
      </p>

      <div className="flex flex-col gap-0.5">
        {NAV.map(({ to, label, end, icon }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            className={({ isActive }) =>
              `group ${styles.navLinkBase} ${isActive ? styles.navLinkActive : styles.navLinkInactive}`
            }
          >
            {({ isActive }) => (
              <>
                {icon(isActive)}
                {label}
              </>
            )}
          </NavLink>
        ))}
      </div>

      <div className={styles.bottomLinks}>
        <a
          href="https://github.com/your-org/groovecast-sdk"
          target="_blank"
          rel="noopener noreferrer"
          className={`group ${styles.externalLink}`}
        >
          <svg
            className="w-4 h-4 text-slate-700 group-hover:text-slate-500 transition-colors"
            viewBox="0 0 20 20"
            fill="currentColor"
          >
            <path fillRule="evenodd" d="M12.316 3.051a1 1 0 01.633 1.265l-4 12a1 1 0 11-1.898-.632l4-12a1 1 0 011.265-.633zM5.707 6.293a1 1 0 010 1.414L3.414 10l2.293 2.293a1 1 0 11-1.414 1.414l-3-3a1 1 0 010-1.414l3-3a1 1 0 011.414 0zm8.586 0a1 1 0 011.414 0l3 3a1 1 0 010 1.414l-3 3a1 1 0 11-1.414-1.414L16.586 10l-2.293-2.293a1 1 0 010-1.414z" clipRule="evenodd" />
          </svg>
          SDK Docs
        </a>
      </div>
    </nav>
  );
}
