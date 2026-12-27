final _values=<String,String>{};
String? readPending(String owner)=>_values[owner];
bool savePending(String owner,String value){_values[owner]=value;return true;}
void clearPending(String owner)=>_values.remove(owner);
