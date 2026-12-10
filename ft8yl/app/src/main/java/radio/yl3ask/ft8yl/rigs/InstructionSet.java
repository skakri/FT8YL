package radio.yl3ask.ft8yl.rigs;

public class InstructionSet {
    public  static final int ICOM=0;
    public  static final int YAESU_2=1;//5-byte data, 817
    public  static final int YAESU_3_9=2;//9-byte frequency
    public  static final int YAESU_3_8=3;//8-byte frequency
    public  static final int YAESU_3_450=4;//PTT TX does not work
    public  static final int KENWOOD_TK90=5;//11-byte frequency, only works in VFO mode
    public  static final int YAESU_DX10=6;//9 bytes, DATA-U mode
    public  static final int KENWOOD_TS590=7;//11-byte frequency, VFO mode, FX-4CR
    public  static final int GUOHE_Q900=8;//Guohe Q900, 5 bytes received at once, unlike Yaesu gen 2
    public  static final int XIEGUG90S=9;//Xiegu G90S, Icom-compatible commands, but does not report frequency changes; must poll
    public  static final int ELECRAFT=10;//Elecraft k3
    public  static final int FLEX_CABLE=11;//FLEX6000;
    public  static final int FLEX_NETWORK=12;//Flex network connection;
    public  static final int XIEGU_6100=13;//Xiegu X6100;
    public  static final int KENWOOD_TS2000=14;//Kenwood TS2000, TX command is TX0;
    public  static final int WOLF_SDR_DIGU=15;//UA3REO Wolf SDR, DIG-U mode, Yaesu 450D compatible;
    public  static final int WOLF_SDR_USB=16;//UA3REO Wolf SDR, USB mode, Yaesu 450D compatible;

    public  static final int TRUSDX=17;//(tr)USDX;
    public  static final int KENWOOD_TS570=18;//KENWOOD TS-570D
    public  static final int YAESU_3_9_U_DIG=19;//KENWOOD TS-570D

    public static final int XIEGU_6100_FT8CNS=20;//6100 ft8cns version
    public static final int YAESU_847=21;//Ft-847
    public static final int ICOM_756=22;//Ft-847
	public static final int QRPLAB_QMX=23; // QRP Lab QMX
	
	public static final int TX_500MP=24; // QRP LAB
	
	public static final int YAESU_FTX1=25; // YAESU FTX1
	
    




}
