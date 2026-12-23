# invoice-sender

Sends each customer their latest invoice by email, retrying when the mail server fails.

## Usage

```bash
java -jar invoice-sender.jar --customer C-1042 --max-retries 3
```

## Options

| Option | What it does |
|---|---|
| `--customer ID` | The customer to send the invoice to |
| `--max-retries N` | How many times to retry a failed send (default 3) |

## Configuration

| Variable | Default | What it does |
|---|---|---|
| `INVOICE_TIMEOUT_SECONDS` | `30` | How long to wait for the mail server, in seconds |
| `INVOICE_FROM` | `billing@example.com` | The address invoices come from |

## Using it from code

```java
InvoiceSender sender = new InvoiceSender(mailer);
boolean sent = sender.send("C-1042");
```

## License

MIT
