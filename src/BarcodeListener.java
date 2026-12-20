import com.fazecast.jSerialComm.*;

public class BarcodeListener {
    private final SerialPort port;
    private final BarcodeProcessor barcodeProcessor;

    public BarcodeListener(BarcodeProcessor barcodeProcessor, String portName, int baud) {
        port = SerialPort.getCommPort(portName);
        port.setBaudRate(baud);
        this.barcodeProcessor = barcodeProcessor;
    }

    public void start() {
        port.openPort();

        port.addDataListener(new SerialPortDataListener() {
            @Override
            public int getListeningEvents() {
                return SerialPort.LISTENING_EVENT_DATA_AVAILABLE;
            }
            //Invoked automatically by jSerialCom
            @Override
            public void serialEvent(SerialPortEvent event) {
                byte[] buffer = new byte[port.bytesAvailable()];
                port.readBytes(buffer, buffer.length);

                // NON-BLOCKING: just print (or hand off to worker if needed)

                System.out.println("Received: " + new String(buffer));
                barcodeProcessor.processInput(new String(buffer));
            }
        });
    }

}
