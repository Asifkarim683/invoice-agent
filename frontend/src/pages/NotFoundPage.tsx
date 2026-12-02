import { useNavigate } from 'react-router-dom';
import { EmptyState } from '../components/StateBlocks';

export function NotFoundPage() {
  const navigate = useNavigate();
  return (
    <div className="card">
      <EmptyState
        title="Page not found"
        description="Page not found."
        actionLabel="Back to dashboard"
        onAction={() => navigate('/')}
      />
    </div>
  );
}
