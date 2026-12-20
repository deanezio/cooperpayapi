import { QRCodeSVG } from 'qrcode.react';
import type { ZraFiscalReceiptDto } from '../types/cooperPay';

interface Props {
  receipt: ZraFiscalReceiptDto;
}

export function ZraReceiptCard({ receipt }: Props) {
  const verifyUrl = receipt.qrVerificationUrl || 'https://sandbox-vsdc.zra.org.zm';

  return (
    <div className="zra-receipt">
      <div style={{ fontWeight: 800, color: 'var(--orange-deep)', marginBottom: 10 }}>
        ZRA Smart Invoice Fiscal Receipt
      </div>
      <div
        style={{
          display: 'inline-block',
          padding: 10,
          background: '#ffffff',
          borderRadius: 12,
          border: '1px solid var(--border)',
          marginBottom: 12,
        }}
      >
        <QRCodeSVG value={verifyUrl} size={154} fgColor="#1f1a17" bgColor="#ffffff" />
      </div>
      <div style={{ textAlign: 'left' }}>
        <div className="kv-row">
          <span className="muted">Receipt #</span>
          <strong className="mono">{receipt.receiptNumber}</strong>
        </div>
        <div className="kv-row">
          <span className="muted">TPIN / Branch</span>
          <strong className="mono">
            {receipt.tpin} / {receipt.branchId}
          </strong>
        </div>
        <div className="kv-row">
          <span className="muted">SDC ID</span>
          <strong className="mono">{receipt.sdcId || 'SANDBOX-SDC'}</strong>
        </div>
        <div className="kv-row">
          <span className="muted">Fiscal Signature</span>
          <strong className="mono">{receipt.fiscalCode}</strong>
        </div>
        {receipt.totTaxAmt !== undefined && (
          <div className="kv-row">
            <span className="muted">VAT ({receipt.vatCatCd || 'A'})</span>
            <strong>ZMW {Number(receipt.totTaxAmt).toFixed(2)}</strong>
          </div>
        )}
      </div>
      <div className="muted mono" style={{ marginTop: 10, wordBreak: 'break-all', fontSize: 11.5 }}>
        {verifyUrl}
      </div>
    </div>
  );
}
