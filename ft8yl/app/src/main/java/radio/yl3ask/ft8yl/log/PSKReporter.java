package radio.yl3ask.ft8yl.log;

import android.util.Log;
import radio.yl3ask.ft8yl.GeneralVariables;

import java.io.*;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.Random;
import java.net.UnknownHostException;

import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ThreadLocalRandom;

import java.util.Date;
import java.text.SimpleDateFormat;
import java.util.Random;

import java.util.ArrayDeque;
import java.util.Queue;

//popular FREQ
//https://pskreporter.info/cgi-bin/psk-freq.pl

// Spec 
// https://pskreporter.info/pskdev.html

//Any
// https://pskreporter.info/cgi-bin/psk-analysis.pl

// static
// https://pskreporter.info/cgi-bin/pskstats.pl

/*
For senderCallsign, frequency, sNR (1 byte), iMD (1 byte), mode, informationSource (1 byte), senderLocator, flowStartSeconds use:

00 02 00 44 99 93 00 08 
80 01 FF FF 00 00 76 8F  
80 05 00 04 00 00 76 8F 
80 06 00 01 00 00 76 8F 
80 07 00 01 00 00 76 8F 
80 0A FF FF 00 00 76 8F 
80 0B 00 01 00 00 76 8F 
80 03 FF FF 00 00 76 8F  
00 96 00 04 

*/

public class PSKReporter {
	public static String TAG = "PSKReporterService";
	
	private static final String PSK_SERVER_HOSTNAME = "report.pskreporter.info"; // host name
	private static final int PSK_SERVER_PORT = 4739; // port
	private static final String CONFIG_FILE = "config.ini"; // sequence number file
	private static final int PSK_TIMER = 5; // timer, 5 minutes

	
	// fields holding the initial values
    private String receiverCallsign; // receiver callsign
	private String receiverLocator;  // receiver grid
	private String receiverAntenna;  // receiver antenna
	private String softWareName;  	 // receiver software
	
	
	
	private int    senderMode;
	private static boolean first_time=true; // to avoid waiting too long, pack and send right away the first time.
		
	private Timer timer; // timer
	private static final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
	private boolean isTaskScheduled = false;
	
	private volatile boolean isSending = false; // sending in progress
	private volatile boolean isRetrying = false; // retry in progress
	
	// fields holding the Record Format packet contents (IPFIX format)
	byte [] psk_header; // version header
	byte [] psk_recordFormatReceiver; // receiver format
	byte [] psk_recordFormatSender;   // sender format
	byte [] psk_recordtReceiver;      // receiver data
	
	//public  ByteBuffer packet_header = ByteBuffer.allocate(512);
	public  ByteBuffer packet_collect = ByteBuffer.allocate(512); // collects sender records waiting to be sent
	private final Object packet_lock = new Object();
	public int header_length=0; // header length (so it isn't recomputed each time)
	public int pack_max_length=0; // estimated max length of one record (to check against the total packet length)
	
	int sequenceNumber; // cumulative sequence number for this IP
	
	Queue<byte[]> byteQueue = new ArrayDeque<>();
	
	// Manual test entry point
    public static void main(String[] args) throws Exception {
		String receiverCallsign = "BU2GF";
		String senderCallsign = "BU2GF";
		int snr = 10;
		double frequency = 14.074; // in MHz
		long epochTime = System.currentTimeMillis() / 1000;
		String mode = "PSK";
		PSKReporter pskReport = new PSKReporter(receiverCallsign,"PL05ra",3,"EFHW",GeneralVariables.APP_NAME);
		
		
		// Add a report
		new Thread(() -> {
			try {
				//pskReport.addReport("BU2GF", (int) (14.074 * 1000000.0), System.currentTimeMillis() / 1000, "CW");
				pskReport.addReport("BV6LC", (byte)-17, (byte) 5,(int) (14.072 * 1000000.0), System.currentTimeMillis() / 1000, "CW","PL03hw");
				//String senderCallsign, int snr,int indb, int frequency, long epochTime, String mode,String senderLocator) throws Exception {
		
				pskReport.packReport();
				pskReport.sendReportAsync();
			} catch (Exception e) {
				e.printStackTrace();
			}
		}).start();
		
		
		//pskReport.addReport("BU2BB",5,(int)(21.074*1000000.0),System.currentTimeMillis() / 1000,"CW");
		//pskReport.addReport("BV6LC",5,(int)(7.074*1000000.0),System.currentTimeMillis() / 1000,"CW");
		
		// send reports without blocking
		//pskReport.packReport();
		//pskReport.sendReportAsync();

		double freq1;
		Random random = new Random();
	boolean run_loop=true;
	while (run_loop) {
			try {
					// pause 1 s (1000 ms)
					Thread.sleep(1000);
					
					for(int i=1;i<=3;i++){
						// generate a random number to decide
						//System.out.println("Rnd " + (random.nextInt(100) + 1) );
						if (  random.nextInt(100) + 1 > 60){
							freq1 = 0.01 + (0.20 - 0.01) * random.nextDouble();
							//this.addReport("BU2BB",5,(int)((14.074+freq1) *1000000.0),System.currentTimeMillis() / 1000,"FT8");
							// PL04SX
							
							try {
								//pskReport.addReport("BU2BB", 5, (int)( (7.074+freq1) * 1000000.0), System.currentTimeMillis() / 1000, "CW");
								new Thread(() -> {
									try {
										int randomValue= random.nextInt(100) + 1;
										if (randomValue > 60) {
											//System.out.println("Pack A");
											// PL05RA - first group
											//pskReport.addReport("BU2BB",  (int) (7.026 * 1000000.0), System.currentTimeMillis() / 1000, "CW");
										} else if (randomValue > 30) {
											// second group
											//System.out.println("Pack B");
											//pskReport.addReport("BU2GF",  (int) (21.026 * 1000000.0), System.currentTimeMillis() / 1000, "CW");
										} else {
											// third group PL05RA
											//System.out.println("Pack C");
											//pskReport.addReport("BV5PF",  (int) (14.026 * 1000000.0), System.currentTimeMillis() / 1000, "CW");
										}
									} catch (Exception e) {
										e.printStackTrace();
									}
								}).start();
								
							} catch (Exception e) {
								e.printStackTrace();  // or handle the exception properly
							}
						}
					}				

					
					
				} catch (InterruptedException e) {
					e.printStackTrace();
				}
		}	
	}

	//	senderCallsign, receiverCallsign, snr, frequency, epochTime, mode);
	
	// constructor 1, for when SoftWare Name is omitted
	public PSKReporter(String receiverCallsign, String receiverLocator,int senderMode,String antenna)  {
			this(receiverCallsign, receiverLocator, senderMode, "", "BV6LC Library");
	}	
    public PSKReporter(String callsign, String locator, int mode, String antenna, String software, String rigName) {
        this(callsign, locator, mode, antenna, software + " " + rigName);
    }

    public void updateReceiverData(String callsign, String locator, String antenna, String rigName) {
        updateReceiverData(callsign, locator, antenna);
    }

	//constructor 2, initializes receiverCallsign, receiverLocator, antenna, softWareName
	// Sender Mode 0:senderCallsign, frequency, mode, informationSource (1 byte), flowStartSeconds use
	// Sender Mode 3:senderCallsign, frequency, sNR (1 byte), iMD (1 byte), mode, informationSource (1 byte), senderLocator, flowStartSeconds use:
    public PSKReporter(String receiverCallsign, String receiverLocator,int senderMode,String antenna,String softWareName)  {
		
		
		
		this.receiverCallsign = receiverCallsign; 
        this.receiverLocator = receiverLocator;
		this.receiverAntenna=antenna;
		this.senderMode=senderMode;
		this.softWareName=softWareName;
		
		ByteBuffer packet = ByteBuffer.allocate(512);
		byte[] recordFormat;
		int packetLength;
		
		//this.sequenceNumber = loadAndIncrementSequenceNumber();
		this.sequenceNumber = 1;
		
		
		// prepare the header ----------------------
		packet.clear();
		packet.put((byte) 0x00); // version
		packet.put((byte) 0x0A); // default version
		packet.putShort((short) 0); // length placeholder (updated later)
		packet.putInt((int) (System.currentTimeMillis() / 1000)); // current timestamp
		packet.putInt(this.sequenceNumber); // sequence number from config
		packet.putInt(new Random().nextInt(Integer.MAX_VALUE)); // random identifier
		
		this.psk_header = new byte[packet.position()];
		packet.flip(); // into Read Mode
		packet.get(this.psk_header);	// store in the class field
		//printHex(this.psk_header);
	
		// prepare the receiver format descriptor ---------------
		packet.clear();
		
		byte paras;
		if( this.receiverAntenna==""){
			paras=0x03;
		}
		else
		{
			paras=0x04;
		}
		
		packet.put(new byte[] {
			(byte) 0x00, (byte) 0x03,
			(byte) 0x00, (byte) 0xFF,  // 36 bytes (00 24).
			(byte) 0x99, (byte) 0x92,  // data is receiver info.
			(byte) 0x00, (byte) paras, (byte) 0x00, (byte) 0x01,
			(byte) 0x80, (byte) 0x02, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F,  //receiver callsign.
			(byte) 0x80, (byte) 0x04, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F,  //receiver locator
			(byte) 0x80, (byte) 0x08, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F  //decoding software.
		});
		
		if( this.receiverAntenna!=""){
			packet.put(new byte[] {
			(byte) 0x80, (byte) 0x09, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F  //decoding software.
			});
			
		}
		
		packet = paddingFor4(packet); // pad to a multiple of 4
		
        packetLength = packet.position(); // Update packet length
        packet.putShort(2, (short) packetLength); // fill in the receiver format length
		
		
		this.psk_recordFormatReceiver = new byte[packet.position()];
		packet.flip(); // into Read Mode
		packet.get(this.psk_recordFormatReceiver); // store in the class field
		//printHex(this.psk_recordFormatReceiver);
		
		
		// prepare the sender format descriptor ---------------
		packet.clear();
		if( this.senderMode==0){
			// CallSign 'BX2AKO/QRP BX2AKP/SOTA' MAX 11
			// Mode CONTESTI MAX 8
			this.pack_max_length= 1+11 +4 +1+8 +1 +4 +4 ; //Padding=4

			packet.put(new byte[] {
				(byte) 0x00, (byte) 0x02,
				(byte) 0x00, (byte) 0xFF,  //0x2C
				(byte) 0x99, (byte) 0x93, 
				(byte) 0x00, (byte) 0x05,
				(byte) 0x80, (byte) 0x01, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //sender callsign
				(byte) 0x80, (byte) 0x05, (byte) 0x00, (byte) 0x04, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //sender frequency (Hz).
				(byte) 0x80, (byte) 0x0A, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //mode.
				(byte) 0x80, (byte) 0x0B, (byte) 0x00, (byte) 0x01, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //information source.
				(byte) 0x00, (byte) 0x96, (byte) 0x00, (byte) 0x04 // flowStartSeconds
			});
		} else if ( this.senderMode==3){
			// Mode CONTESTI MAX 8   senderCallsign=1+11  frequency=4 sNR =1 iMD =1  mode=1+8 informationSource =1 senderLocator=1+6 flowStartSeconds=4
			this.pack_max_length= 1+11 +4 +1 +1 +1+8 +1 +1+6 +4 ; //Padding=4
			packet.put(new byte[] {
				(byte) 0x00, (byte) 0x02,
				(byte) 0x00, (byte) 0xFF,  //0x2C
				(byte) 0x99, (byte) 0x93, 
				(byte) 0x00, (byte) 0x08, // 8 Items
				(byte) 0x80, (byte) 0x01, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //sender callsign
				(byte) 0x80, (byte) 0x05, (byte) 0x00, (byte) 0x04, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //sender frequency (Hz).
				(byte) 0x80, (byte) 0x06, (byte) 0x00, (byte) 0x01, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //sNR (1 byte)
				(byte) 0x80, (byte) 0x07, (byte) 0x00, (byte) 0x01, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //iMD (1 byte)
				(byte) 0x80, (byte) 0x0A, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //mode.
				(byte) 0x80, (byte) 0x0B, (byte) 0x00, (byte) 0x01, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //information source.
				(byte) 0x80, (byte) 0x03, (byte) 0xFF, (byte) 0xFF, (byte) 0x00, (byte) 0x00, (byte) 0x76, (byte) 0x8F, //sender locator
				(byte) 0x00, (byte) 0x96, (byte) 0x00, (byte) 0x04
			});
		} else {
			
		}
		packet = paddingFor4(packet); // pad to a multiple of 4
        packetLength = packet.position(); // Update packet length
        packet.putShort(2, (short) packetLength); // fill in the format length
		
		this.psk_recordFormatSender = new byte[packet.position()];
		packet.flip(); // into Read Mode
		packet.get(this.psk_recordFormatSender); // store in the class field
		//printHex(this.psk_recordFormatSender);
		
		// prepare the receiver data ---------------
		this.setReceiverData(receiverCallsign,receiverLocator,receiverAntenna);
		/*
		packet.clear();
		packet.put((byte) 0x99);
        packet.put((byte) 0x92);
        packet.putShort((short) 0xFF); //length 32 bytes (00 20)
		byte[] receiverCallsignBytes = receiverCallsign.getBytes(StandardCharsets.UTF_8);
			
        packet.put((byte) receiverCallsignBytes.length); // variable length
        packet.put(receiverCallsignBytes);  // string

        byte[] locatorBytes = receiverLocator.getBytes(StandardCharsets.UTF_8);
        packet.put((byte) locatorBytes.length); // variable length
        packet.put(locatorBytes); // string


		byte[] softwareBytes = this.softWareName.getBytes(StandardCharsets.UTF_8);
        //byte[] softwareBytes = "FT8TW v0.925".getBytes(StandardCharsets.UTF_8);
        packet.put((byte) softwareBytes.length); // variable length
        packet.put(softwareBytes); // string
		
		if( this.receiverAntenna!=""){ // add antenna info
			byte[] AntennaBytes = this.receiverAntenna.getBytes(StandardCharsets.UTF_8);
			packet.put((byte) AntennaBytes.length); // variable length
			packet.put(AntennaBytes); // string
		}
		
		
		packet = paddingFor4(packet); // pad to a multiple of 4
        packetLength = packet.position(); // Update packet length
        packet.putShort(2, (short) packetLength);
		
		this.psk_recordtReceiver = new byte[packet.position()];
		packet.flip(); // into Read Mode
		packet.get(this.psk_recordtReceiver); // store in the class field
		*/
    }
	
	public void setReceiverData(String receiverCallsign, String receiverLocator,String receiverAntenna){
		ByteBuffer packet = ByteBuffer.allocate(512);
		int packetLength;
		
		// prepare the receiver data ---------------
		packet.clear();
		packet.put((byte) 0x99);
		packet.put((byte) 0x92);
		packet.putShort((short) 0xFF); //length 32 bytes (00 20)
		byte[] receiverCallsignBytes = receiverCallsign.getBytes(StandardCharsets.UTF_8);
			
		packet.put((byte) receiverCallsignBytes.length); // variable length
		packet.put(receiverCallsignBytes);  // string

		byte[] locatorBytes = receiverLocator.getBytes(StandardCharsets.UTF_8);
		packet.put((byte) locatorBytes.length); // variable length
		packet.put(locatorBytes); // string


		byte[] softwareBytes = this.softWareName.getBytes(StandardCharsets.UTF_8);
		//byte[] softwareBytes = "FT8TW v0.925".getBytes(StandardCharsets.UTF_8);
		packet.put((byte) softwareBytes.length); // variable length
		packet.put(softwareBytes); // string
		
		if( receiverAntenna!=""){ // add antenna info
			byte[] AntennaBytes = receiverAntenna.getBytes(StandardCharsets.UTF_8);
			packet.put((byte) AntennaBytes.length); // variable length
			packet.put(AntennaBytes); // string
		}
		
		
		packet = paddingFor4(packet); // pad to a multiple of 4
		packetLength = packet.position(); // Update packet length
		packet.putShort(2, (short) packetLength);
		
		this.psk_recordtReceiver = new byte[packet.position()];
		packet.flip(); // into Read Mode
		packet.get(this.psk_recordtReceiver); // store in the class field
	
		
		
		// compute the fixed length so far
		this.header_length=this.psk_header.length +
		this.psk_recordFormatReceiver.length +
		this.psk_recordFormatSender.length+
		this.psk_recordtReceiver.length;
	}
	
	
	public void updateReceiverData(String receiverCallsign, String receiverLocator,String receiverAntenna){
		if( !(this.receiverCallsign.equalsIgnoreCase(receiverCallsign) && this.receiverLocator.equalsIgnoreCase(receiverLocator)
			&& this.receiverAntenna.equalsIgnoreCase(receiverAntenna)) ) {
				
			this.receiverCallsign = receiverCallsign;
			this.receiverLocator = receiverLocator;
			this.receiverAntenna = receiverAntenna;
			this.setReceiverData(this.receiverCallsign,this.receiverLocator ,this.receiverAntenna);
			}
				
		
	}
	
	
	
	public void sendReportAsync() {
		new Thread(() -> {
			try {
				sendReport(); // run sendReport on a new thread
			} catch (Exception e) {
				 e.printStackTrace(); // print the full stack trace
				//synchronized (this) { // ensure thread safety
				//	isSending = false; // mark sending as finished
				//}
				
			}
		}).start();
	}
	
	public void sendReport() throws Exception { 
		byte [] collect_data;
		byte [] send_data;
		int data_length=0;
		ByteBuffer send_packet = ByteBuffer.allocate(512);
		byte [] test_data;
		boolean send_error=false;
		
		//Log.d(TAG,packetToHex(udpPacket));
		Log.d(TAG,"#sendReport ---Start-----");
		if(isSending){
			return;
		}
		isSending=true; // mark as sending
		
		// simulate delay
		boolean sim_delay=false;
		if (sim_delay){
			Thread.sleep(1000*60*1); // pause 1 min
			//System.out.println("   #######################################" + this.byteQueue.size() );
		}
		while ( (!this.byteQueue.isEmpty() )  ) {
			send_error=false;
            //byte[] data = byteQueue.poll();
			byte[] data = byteQueue.peek();
			
			
			// Send packet
			try (DatagramSocket socket = new DatagramSocket()) {
				InetAddress address = InetAddress.getByName(PSK_SERVER_HOSTNAME);

				DatagramPacket udpPacket = new DatagramPacket(data, data.length, address, this.PSK_SERVER_PORT);
				socket.send(udpPacket);
				
				// simulate a network outage
				boolean sim_timeout=false;
				if ((new Random().nextInt(10) < 5) && sim_timeout) { // simulate send failure at a 50% rate
					
					
					//synchronized (this) { // ensure thread safety
					//	//isSending = false; // mark as sending
					//	send_error=true;//
					throw new Exception("   Simulated network error BBBBB.!!!!!!!!!");
				}
				
				
			}catch (Exception e) {
				//System.err.println("ERRERRERR");
				
				

				//synchronized (this) { // ensure thread safety
				send_error=true;
				//isSending = false; // mark as sending
				//isRetrying = true;
				//break;
				//}
				//notifyAll(); // notify all waiting threads
				//System.out.println("Skipping this send and will retry in the next scheduled task.");
			}
		
			if (!send_error){
				isRetrying=false;
				byteQueue.poll(); // remove only after sending completes
			}
			//else{
			else{
				break;
			}
			//	isRetrying=false;
				
				//synchronized (this) {
			//	byteQueue.poll(); // remove only after sending completes
				//}
				//System.out.println("Sending DONE OOOOO--------------");
			//}
			//System.out.println("   ######---------->>>>");
			//System.out.println("   Que Size:" + this.byteQueue.size() + " Quy St:" + this.byteQueue.isEmpty() + " Retry:"+isRetrying);
			//System.out.println( "   While=" + ((!this.byteQueue.isEmpty()) && (isRetrying==false)) );

			
        }
		
		if(send_error){
			//exponential backoff: retry delay grows with the number of failed sends, starting at 2 s, capped at 600 s.
			int dealy=Math.min(600, (int) (2 * Math.pow(2, this.byteQueue.size() - 1)));
			this.resetAndStartTimer(dealy); // changed: reset and start the timer with the backoff delay
		}
		else{	
			this.resetAndStartTimer(0); // changed: reset and start the timer
		}
		
		isSending=false;
		
		//System.out.println("Send Report" + this.packet_collect.position() );
		//System.out.println("   Send Finished -- Queue - " + this.byteQueue.size() );
	
    }
	
	public void resetAndStartTimer(int delay) {
		if (timer != null) {
			timer.cancel(); // cancel the current timer
			timer = new Timer(); // create a new timer
		}
		timer = new Timer(); // make sure timer is reinitialized

		isTaskScheduled = false; // reset the scheduling state
		scheduleNextTask(delay); // schedule the next task
	}

	public void scheduleNextTask(int delay) {
		int baseDelay;
		int randomDelay;
		long nextExecutionTime;
		
		// fixed delay plus a random value
		if(delay!=0){
			baseDelay=delay*1000;
			randomDelay=0;
		}
		else{
			baseDelay = this.PSK_TIMER * 60 * 1000; // 5 minutes
			randomDelay = ThreadLocalRandom.current().nextInt(0, 10000); // random, up to 10 s
		}
		nextExecutionTime = System.currentTimeMillis() + baseDelay + randomDelay;
		
		
		if (isTaskScheduled) {
			return; // a timer is already scheduled, avoid scheduling twice
		}
		isTaskScheduled = true;

		// get and print the current time
		String currentTime = dateFormat.format(new Date());

		// expected next start time
		String nextRunTime = dateFormat.format(new Date(nextExecutionTime));

		timer.schedule(new TimerTask() {
			@Override
			public void run() {
				try {
					//PSKReporter.this.sendReport();
					PSKReporter.this.sendReportAsync();
					
					isTaskScheduled = false; // reset the flag after running
					// compute the fixed interval until the next run
					scheduleNextTask(0);
				} catch (Exception e) {
				}
			}
		}, nextExecutionTime - System.currentTimeMillis());
	}
	
	// Mode 0 , senderCallsign ,frequency ,epochTime,mode
	public void addReport(String senderCallsign,  int frequency, long epochTime, String mode) throws Exception {
		addReport(senderCallsign,0,0,frequency,epochTime,mode,"");
	}
	
	public void addReport(String senderCallsign, int snr,int indb, int frequency, long epochTime, String mode,String senderLocator) throws Exception {
		synchronized (packet_lock) {
		//if( (this.header_length + this.packet_collect.position() + this.pack_max_length) >=511 ){
		//	System.out.println("Drop!!!");
		//	return;
		//}
		//System.out.println("Packet_Coll size:" + this.packet_collect.position() +" /"+ this.packet_collect.capacity());
		
		// for the first packet, add the packet header
		if ( (this.packet_collect.position())==0) {
			this.packet_collect.put((byte) 0x99);
			this.packet_collect.put((byte) 0x93);
			this.packet_collect.putShort((short) 0x2C);
		}
        
		if(this.senderMode==0){
			byte[] senderCallsignBytes = senderCallsign.getBytes(StandardCharsets.UTF_8);
				
			this.packet_collect.put((byte) senderCallsignBytes.length);
			this.packet_collect.put(senderCallsignBytes);
				
			this.packet_collect.putInt( frequency); // frequency in Hz
				
			byte[] modeBytes = mode.getBytes(StandardCharsets.UTF_8);
			this.packet_collect.put((byte) modeBytes.length);
			this.packet_collect.put(modeBytes);
					
			this.packet_collect.put((byte) 0x01); // Information source
				
			this.packet_collect.putInt((int) epochTime); // UNIX time
		}
		else if(this.senderMode==3){
			byte[] senderCallsignBytes = senderCallsign.getBytes(StandardCharsets.UTF_8);
				
			this.packet_collect.put((byte) senderCallsignBytes.length);
			this.packet_collect.put(senderCallsignBytes);
			
			this.packet_collect.putInt( frequency); // frequency in Hz
			
			//----SNR
			if(snr >= -128 && snr <= 127) {
				this.packet_collect.put((byte) snr); // sNR
			}
			else{
				this.packet_collect.put((byte) 0); // sNR
			}
			//----SNDB
			if(indb >= -128 && indb <= 127) {
				this.packet_collect.put((byte) indb); // sNR
			}
			else{
				this.packet_collect.put((byte) 0); // sNR
			}
			//this.packet_collect.put((byte) indb); // iMD 
			
			byte[] modeBytes = mode.getBytes(StandardCharsets.UTF_8);
			this.packet_collect.put((byte) modeBytes.length);
			this.packet_collect.put(modeBytes);
			
			this.packet_collect.put((byte) 0x01); // Information source
			
			byte[] senderLocatorBytes = senderLocator.getBytes(StandardCharsets.UTF_8);
			this.packet_collect.put((byte) senderLocatorBytes.length);
			this.packet_collect.put(senderLocatorBytes);
			
			this.packet_collect.putInt((int) epochTime); // UNIX time
		}
		else {
			throw new Exception("   UnKnow Send Mode!!!!!");
		}
		
        

		
		if( (this.header_length + this.packet_collect.position() + this.pack_max_length) >=511){
			
			packReport();
		
			// lock only the part that touches the queue
			//synchronized (this.byteQueue) {
			//sendReportAsync();
			//}
		}
		}
	}
	public boolean firstTime(){
		if(first_time){
			first_time=false;
			packReport();
			return true;
		}
		else{
			return false;
		}
		
	}
	
	public void packReport(){
		synchronized (packet_lock) {
			
		ByteBuffer byteBuffer512 = ByteBuffer.allocate(512); // for assembly
		byte [] byteData512;
		
		byte [] byteDataCollect;
		 
		
		 
		int data_length=0;
		
		
		// add the header data
		byteBuffer512.put(this.psk_header);
		byteBuffer512.put(this.psk_recordFormatReceiver);
		byteBuffer512.put(this.psk_recordFormatSender);
		// add the receiving station info
		byteBuffer512.put(this.psk_recordtReceiver);
			

			
			
		// add the content (received sender info, pack_collect)
		this.packet_collect = paddingFor4(this.packet_collect); // pad to a multiple of 4
		data_length =this.packet_collect.position();
		this.packet_collect.putShort(2, (short) data_length);
		byteDataCollect = new byte[data_length];
		
		this.packet_collect.flip();
		this.packet_collect.get(byteDataCollect);
		
		
		byteBuffer512.put(byteDataCollect);
		this.packet_collect.clear();
		
		//System.out.println("-Data Length--- "+this.packet_data.position() );
		data_length =byteBuffer512.position();
		byteBuffer512.putShort(2, (short) data_length); // update the total data length
		byteBuffer512.putInt(4,(int) (System.currentTimeMillis() / 1000)); // update the packet time
		byteBuffer512.putInt(8,(int) (this.sequenceNumber) ); // update the packet sequence number
		byteBuffer512.flip();
		
		byteData512 = new byte[data_length];
		//byteCollect512= new byte[data_length];
		
		//this.packet_collect.mark(); // mark the current state
		byteBuffer512.get(byteData512);
		
		this.byteQueue.offer(byteData512);
		this.sequenceNumber++;
		
		byteBuffer512.clear();
		
		}
		
		sendReportAsync();
	}
	

    
    // Load sequence number from ini file, increment it, and save it back
    private static int loadAndIncrementSequenceNumber() {
        Properties config = new Properties();
        File configFile = new File(CONFIG_FILE);
        int sequenceNumber = 7; // Default start value

        // Load the current sequence number from file
        try (FileInputStream input = new FileInputStream(configFile)) {
            config.load(input);
            sequenceNumber = Integer.parseInt(config.getProperty("sequenceNumber", "7"));
        } catch (IOException e) {
        }

        // Increment the sequence number
        sequenceNumber++;

        // Save the incremented sequence number back to the config file
        config.setProperty("sequenceNumber", Integer.toString(sequenceNumber));
        try (FileOutputStream output = new FileOutputStream(configFile)) {
            config.store(output, "PSK Reporter Configuration");
        } catch (IOException e) {
            e.printStackTrace();
        }

        return sequenceNumber;
    }
	
	public static String packetToHex(DatagramPacket packet) {
        byte[] data = packet.getData();
        int length = packet.getLength();
        StringBuilder hexString = new StringBuilder(length * 2);

        for (int i = 0; i < length; i++) {
            String hex = Integer.toHexString(data[i] & 0xFF);
            if (hex.length() == 1) {
                hexString.append('0'); // add a leading 0 so each byte is two digits
            }
            hexString.append(hex);
            hexString.append(" ");
        }

        return hexString.toString().toUpperCase().trim(); // uppercase and trim the trailing space
    }
	
	

	private ByteBuffer paddingFor4(ByteBuffer buffer) {
		// compute the current position()
        int currentPos = buffer.position();
		// compute the number of padding bytes needed
        int paddingBytes = (4 - (currentPos % 4)) % 4;
		// pad with 0x00 until position() is a multiple of 4
        for (int i = 0; i < paddingBytes; i++) {
            buffer.put((byte) 0x00);
        }
        return buffer;
    }		
			
	
}