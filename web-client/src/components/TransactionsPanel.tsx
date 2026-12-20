import { useEffect, useState } from 'react';
import { RefreshCw } from 'lucide-react';
import type { CooperPayApiClient } from '../api/cooperPayClient';
import type {
  CollectionTransactionDto,
  TransactionListResponse,
  ZraFiscalReceiptDto,
} from '../types/cooperPay';
import { ZraReceiptCard } from './ZraReceiptCard';

interface Props {
  api: CooperPayApiClient;
}

export function TransactionsPanel({ api }: Props) {
  const [txns, setTxns] = useState<TransactionListResponse | null>(null);
  const [collections, setCollections] = useState<CollectionTransactionDto[]>([]);
  const [receiptModal, setReceiptModal] = useState<ZraFiscalReceiptDto | null>(null);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');

  async function load() {
    setError('');
    try {
      const [tRes, cRes] = await Promise.all([api.listTransactions(), api.listCollections(50)]);
      setTxns(tRes.data || null);
      setCollections(cRes.data || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load transactions');
    }
  }

  async function handleCapture(id: string) {
    try {
      await api.capturePaymentIntent(id);
      setNotice(`Captured ${id}.`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Capture failed');
    }
  }

  async function handleRefund(id: string) {
    try {
      await api.createRefund({
        paymentIntentId: id,
        reason: 'REQUESTED_BY_CUSTOMER',
        notes: 'Refunded from Cooper Pay Web Portal',
      });
      setNotice(`Refund issued for ${id} (ZRA Credit Note generated if enabled).`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Refund failed');
    }
  }

  useEffect(() => {
    load();
  }, [api]);

  return (
    <div>
      {error && <div className="alert alert-err">{error}</div>}
      {notice && <div className="alert alert-ok">{notice}</div>}

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
        <h3 style={{ margin: 0 }}>Transactions, Collections &amp; Refunds</h3>
        <button type="button" className="btn btn-outline btn-sm" onClick={load}>
          <RefreshCw size={14} /> Refresh
        </button>
      </div>

      <div className="card">
        <div className="card-banner">Payment Intents</div>
        <div className="card-body" style={{ overflowX: 'auto' }}>
          <table>
            <thead>
              <tr>
                <th>ID</th>
                <th>Amount</th>
                <th>Method</th>
                <th>Status</th>
                <th>ZRA Receipt</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {!txns?.intents.length ? (
                <tr>
                  <td colSpan={6} className="muted">
                    No Payment Intents yet. Run a card/NFS payment in Customer Checkout!
                  </td>
                </tr>
              ) : (
                txns.intents.map((pi) => (
                  <tr key={pi.id}>
                    <td className="mono">{pi.id}</td>
                    <td>
                      <strong>
                        {pi.currency} {(pi.amountMinor / 100).toFixed(2)}
                      </strong>
                    </td>
                    <td>{pi.paymentMethod?.displayLabel || '—'}</td>
                    <td>
                      <span className={`badge ${pi.status === 'SUCCEEDED' ? 'badge-ok' : 'badge-warn'}`}>
                        {pi.status}
                      </span>
                    </td>
                    <td>
                      {pi.zraFiscalReceipt ? (
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          onClick={() => setReceiptModal(pi.zraFiscalReceipt!)}
                        >
                          QR #{pi.zraFiscalReceipt.receiptNumber}
                        </button>
                      ) : (
                        '—'
                      )}
                    </td>
                    <td style={{ display: 'flex', gap: 6 }}>
                      {pi.status === 'REQUIRES_CAPTURE' && (
                        <button type="button" className="btn btn-ok btn-sm" onClick={() => handleCapture(pi.id)}>
                          Capture
                        </button>
                      )}
                      {pi.status === 'SUCCEEDED' && pi.amountCapturedMinor - pi.amountRefundedMinor > 0 && (
                        <button type="button" className="btn btn-outline btn-sm" onClick={() => handleRefund(pi.id)}>
                          Refund
                        </button>
                      )}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <div className="card-banner">Collections (Mobile Money, Card &amp; ZRA PRN)</div>
        <div className="card-body" style={{ overflowX: 'auto' }}>
          <table>
            <thead>
              <tr>
                <th>Internal Ref</th>
                <th>Provider</th>
                <th>Amount</th>
                <th>PRN</th>
                <th>Status</th>
                <th>ZRA Receipt</th>
              </tr>
            </thead>
            <tbody>
              {!collections.length ? (
                <tr>
                  <td colSpan={6} className="muted">
                    No collections recorded yet.
                  </td>
                </tr>
              ) : (
                collections.map((c) => (
                  <tr key={c.internal_reference}>
                    <td className="mono">{c.internal_reference}</td>
                    <td>{c.institution_name}</td>
                    <td>
                      <strong>
                        {c.transaction_currency} {c.transaction_amount.toFixed(2)}
                      </strong>
                    </td>
                    <td>{c.prn ? <span className="badge badge-info">{c.prn}</span> : '—'}</td>
                    <td>
                      <span className={`badge ${c.transaction_status === 'COMPLETED' ? 'badge-ok' : 'badge-warn'}`}>
                        {c.transaction_status}
                      </span>
                    </td>
                    <td>
                      {c.zra_fiscal_receipt ? (
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          onClick={() => setReceiptModal(c.zra_fiscal_receipt!)}
                        >
                          QR #{c.zra_fiscal_receipt.receiptNumber}
                        </button>
                      ) : (
                        '—'
                      )}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {receiptModal && (
        <div className="modal-overlay" onClick={() => setReceiptModal(null)}>
          <div className="modal-box" style={{ maxWidth: 460 }} onClick={(e) => e.stopPropagation()}>
            <div className="modal-content">
              <ZraReceiptCard receipt={receiptModal} />
            </div>
            <div className="modal-foot">
              <button type="button" className="btn btn-primary" onClick={() => setReceiptModal(null)}>
                Close
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
