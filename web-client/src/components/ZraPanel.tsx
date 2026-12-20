import { useEffect, useState } from 'react';
import { RefreshCw, RotateCcw } from 'lucide-react';
import type { CooperPayApiClient } from '../api/cooperPayClient';
import type { ZraBranchDeviceDto, ZraFiscalInvoiceDto, ZraFiscalReceiptDto } from '../types/cooperPay';
import { ZraReceiptCard } from './ZraReceiptCard';

interface Props {
  api: CooperPayApiClient;
}

export function ZraPanel({ api }: Props) {
  const [device, setDevice] = useState<ZraBranchDeviceDto | null>(null);
  const [invoices, setInvoices] = useState<ZraFiscalInvoiceDto[]>([]);
  const [selectedReceipt, setSelectedReceipt] = useState<ZraFiscalReceiptDto | null>(null);
  const [itemName, setItemName] = useState('Cooper Pay Retail Order');
  const [unitPrice, setUnitPrice] = useState('250.00');
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');

  async function load() {
    setError('');
    try {
      const [dRes, iRes] = await Promise.all([api.getZraDevice(), api.listZraInvoices(50)]);
      setDevice(dRes.data || null);
      setInvoices(iRes.data || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load ZRA Smart Invoice data');
    }
  }

  async function fiscalizeManual() {
    setError('');
    try {
      const res = await api.submitManualZraInvoice({
        customerName: 'Chanda Mwansa',
        currency: 'ZMW',
        paymentType: 'MOBILE_MONEY',
        items: [
          {
            itemName: itemName.trim() || 'Item',
            quantity: 1,
            unitPriceTaxInclusive: parseFloat(unitPrice) || 100,
            taxCategory: 'A',
          },
        ],
      });
      setNotice(res.message);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Manual fiscalization failed');
    }
  }

  async function retryPending() {
    setError('');
    try {
      const res = await api.retryPendingZraInvoices();
      setNotice(res.message);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Retry failed');
    }
  }

  async function creditNote(cisInvcNo: string) {
    setError('');
    try {
      const res = await api.issueZraCreditNote(cisInvcNo);
      setNotice(res.message);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Credit note failed');
    }
  }

  useEffect(() => {
    load();
  }, [api]);

  return (
    <div>
      {error && <div className="alert alert-err">{error}</div>}
      {notice && <div className="alert alert-ok">{notice}</div>}

      <div className="card">
        <div className="card-banner">
          <span>ZRA Smart Invoice VSDC Branch Device</span>
          <div style={{ display: 'flex', gap: 8 }}>
            <button type="button" className="btn btn-outline btn-sm" onClick={retryPending}>
              <RotateCcw size={14} /> Retry Offline Queue
            </button>
            <button type="button" className="btn btn-outline btn-sm" onClick={load}>
              <RefreshCw size={14} /> Refresh
            </button>
          </div>
        </div>
        <div className="card-body">
          {device ? (
            <div className="grid-3">
              <div>
                <div className="muted">TPIN / Branch</div>
                <strong className="mono">
                  {device.tpin} / {device.bhfId}
                </strong>
              </div>
              <div>
                <div className="muted">Mode &amp; Status</div>
                <span className="badge badge-ok">{device.initialized ? 'INITIALIZED' : 'PENDING'}</span>{' '}
                <span className="badge badge-info">{device.vsdcMode}</span>
              </div>
              <div>
                <div className="muted">SDC / Counters</div>
                <strong className="mono">
                  {device.sdcId || '—'} • Inv #{device.lastInvcNo} / Rcpt #{device.lastRcptNo}
                </strong>
              </div>
            </div>
          ) : (
            <div className="muted">Loading VSDC branch status...</div>
          )}

          <div
            style={{
              marginTop: 16,
              paddingTop: 14,
              borderTop: '1px solid var(--border)',
              display: 'flex',
              gap: 10,
              flexWrap: 'wrap',
              alignItems: 'end',
            }}
          >
            <div className="field" style={{ flex: 2, minWidth: 200, marginBottom: 0 }}>
              <label>Quick Manual Fiscal Invoice Item</label>
              <input value={itemName} onChange={(e) => setItemName(e.target.value)} />
            </div>
            <div className="field" style={{ flex: 1, minWidth: 140, marginBottom: 0 }}>
              <label>Price (ZMW incl. 16% VAT)</label>
              <input type="number" step="0.01" value={unitPrice} onChange={(e) => setUnitPrice(e.target.value)} />
            </div>
            <button type="button" className="btn btn-primary" onClick={fiscalizeManual}>
              Submit to ZRA VSDC
            </button>
          </div>
        </div>
      </div>

      <div className="card">
        <div className="card-banner">Fiscalized Invoices &amp; Credit Notes</div>
        <div className="card-body" style={{ overflowX: 'auto' }}>
          <table>
            <thead>
              <tr>
                <th>CIS Invoice #</th>
                <th>Type</th>
                <th>Total / VAT</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {!invoices.length ? (
                <tr>
                  <td colSpan={5} className="muted">
                    No ZRA invoices recorded yet.
                  </td>
                </tr>
              ) : (
                invoices.map((inv) => (
                  <tr key={inv.id}>
                    <td className="mono">{inv.cisInvcNo}</td>
                    <td>
                      <span className={`badge ${inv.rcptTyCd === 'R' ? 'badge-warn' : 'badge-info'}`}>
                        {inv.rcptTyCd === 'R' ? 'CREDIT NOTE' : 'SALES'}
                      </span>
                    </td>
                    <td>
                      <strong>
                        {inv.currency} {inv.totAmt.toFixed(2)}
                      </strong>
                      <div className="muted">VAT: {inv.totTaxAmt.toFixed(2)}</div>
                    </td>
                    <td>
                      <span className={`badge ${inv.fiscalStatus === 'FISCALIZED' ? 'badge-ok' : 'badge-warn'}`}>
                        {inv.fiscalStatus}
                      </span>
                    </td>
                    <td style={{ display: 'flex', gap: 6 }}>
                      <button
                        type="button"
                        className="btn btn-outline btn-sm"
                        onClick={() =>
                          setSelectedReceipt({
                            receiptNumber: inv.rcptNo ? `ZRA-SI-${inv.rcptNo}` : inv.cisInvcNo,
                            fiscalCode: inv.rcptSign || 'PENDING',
                            tpin: inv.tpin,
                            branchId: inv.bhfId,
                            qrVerificationUrl: inv.qrCodeUrl || `https://sandbox-vsdc.zra.org.zm/verify/${inv.cisInvcNo}`,
                            issuedAt: inv.updatedAt,
                            sdcId: inv.sdcId,
                            totTaxAmt: inv.totTaxAmt,
                            totAmt: inv.totAmt,
                            vatCatCd: inv.vatCatCd,
                            fiscalStatus: inv.fiscalStatus,
                          })
                        }
                      >
                        QR Receipt
                      </button>
                      {inv.rcptTyCd === 'S' && inv.fiscalStatus === 'FISCALIZED' && (
                        <button type="button" className="btn btn-primary btn-sm" onClick={() => creditNote(inv.cisInvcNo)}>
                          Credit Note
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

      {selectedReceipt && (
        <div className="modal-overlay" onClick={() => setSelectedReceipt(null)}>
          <div className="modal-box" style={{ maxWidth: 460 }} onClick={(e) => e.stopPropagation()}>
            <div className="modal-content">
              <ZraReceiptCard receipt={selectedReceipt} />
            </div>
            <div className="modal-foot">
              <button type="button" className="btn btn-primary" onClick={() => setSelectedReceipt(null)}>
                Close
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
