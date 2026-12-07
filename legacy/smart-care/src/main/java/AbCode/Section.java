package AbCode;

import java.util.ArrayList;

public class Section {
	private int sectionId;
	private String name;
	private ArrayList<Room> rooms;
	
	public Section(int sectionId, String name) {
		this.sectionId = sectionId;
		this.name = name;
		rooms = new ArrayList<Room>();
	}
	
	public int Get_ID() {
		return sectionId;
	}
	
	public void Add_Room(Room room) {
		rooms.add(room);
	}
	
	public Room Get_Room(int roomNo) {
		for (Room room : rooms) {
			if (room.Get_Room_No() == roomNo) {
				return room;
			}
		}
		
		return null;
	}
	
	public Room Get_Available_Room() {
		for (Room room : rooms) {
			if (room.Is_Available()) {
				return room;
			}
		}
		
		return null;
	}
	
	public String getData() {
		String data = "Section ID: " + sectionId +
				", Name: " + name +
				", Rooms Count: " + rooms.size() + "\n";
		
		for (Room room : rooms) {
			data += "   " + room.getData() + "\n";
		}
		
		return data;
	}
}