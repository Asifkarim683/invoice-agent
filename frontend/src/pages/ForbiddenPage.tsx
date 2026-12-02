import { useNavigate } from 'react-router-dom';
import { EmptyState } from '../components/StateBlocks';

export function ForbiddenPage() {
  const navigate = useNavigate();
  return (
    <div className="card">
      <EmptyState
        title="Access denied"
        description="You do not have access to this page."
        actionLabel="Back to dashboard"
        onAction={() => navigate('/')}
      />
    </div>
  );
}
