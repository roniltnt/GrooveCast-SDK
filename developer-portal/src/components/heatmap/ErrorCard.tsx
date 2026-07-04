import styles from './ErrorCard.module.css';

export interface ErrorCardProps {
  message: string;
  onRetry: () => void;
}

export function ErrorCard({ message, onRetry }: ErrorCardProps) {
  return (
    <div className={styles.wrapper}>
      <div className={styles.card}>
        <p className={styles.message}>{message}</p>
        <button onClick={onRetry} className={styles.retryBtn}>
          Try again
        </button>
      </div>
    </div>
  );
}
