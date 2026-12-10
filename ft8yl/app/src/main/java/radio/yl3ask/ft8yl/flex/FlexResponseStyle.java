package radio.yl3ask.ft8yl.flex;

/**
 * Flex reply types
 * @author BGY70Z
 * @date 2023-03-20
 */
public enum FlexResponseStyle {
    STATUS,//Status info, S+HANDLE
    RESPONSE,//Command response, R+client command sequence number
    HANDLE,//Handle assigned by the radio, H+handle (32-bit hex)
    VERSION,//Version, V+version
    MESSAGE,//Message from the radio, M+message number|message text
    COMMAND,//Send command, C+sequence number|command
    UNKNOW//Unknown reply type
}
